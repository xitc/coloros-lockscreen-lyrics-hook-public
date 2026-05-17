package com.test.lyrichook;

import android.media.MediaMetadata;
import android.media.session.MediaController;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/**
 * LSPosed module: inject lock-screen lyrics for configured third-party players on ColorOS.
 *
 * Three hook layers:
 *  1. Selected player apps — observe playback metadata for logs
 *  2. android (system_server) — bypass Oplus media package gating
 *  3. com.android.systemui — provide lyricInfo dynamically and force lyric entrance
 */
public class MainHook implements IXposedHookLoadPackage {

    private static final String SYSTEMUI_PKG = "com.android.systemui";
    private static final String QQMUSIC_PKG = "com.tencent.qqmusic";
    private static final String NETEASE_PKG = "com.netease.cloudmusic";
    private static final int FALLBACK_LYRIC_ENTRANCE = 20;
    private static final String[] LRC_DIRS = {
        "/sdcard/Lyrics",
        "/sdcard/Download/Lyrics"
    };
    private static final String NO_LRC = "\u0000";
    private static final Map<String, String> LRC_CACHE = new ConcurrentHashMap<>();
    private static final boolean VERBOSE_LOG = false;

    /** Avoid recursion when hooking getString() */
    private static final ThreadLocal<Boolean> inGetString = new ThreadLocal<Boolean>() {
        @Override protected Boolean initialValue() { return false; }
    };
    private static final long ACTION_SEEK_TO = 1L << 8;
    private static final ThreadLocal<String> currentSeekContextPkg = new ThreadLocal<>();

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        String pkg = lpparam.packageName;
        logVerbose("handleLoadPackage: " + pkg);

        if (isTargetPackage(pkg)) {
            hookTargetPlayer(lpparam);
        } else if (SYSTEMUI_PKG.equals(pkg)) {
            hookSystemUI(lpparam);
        } else if ("android".equals(pkg)) {
            hookSystemServer(lpparam);
        }
    }

    // ---- System Server: intercept MediaSession service ----
    private void hookSystemServer(XC_LoadPackage.LoadPackageParam lpparam) {
        logVerbose("system_server loaded");

        try {
            Class<?> mediaControlClass = XposedHelpers.findClass(
                "com.android.server.media.OplusMediaControlService", lpparam.classLoader);

            // ColorOS only tracks some packages for media history / seedling. Force target app through.
            XposedHelpers.findAndHookMethod(mediaControlClass, "isInHistoryPlayInfoWhiteList",
                String.class, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (isTargetPackage((String) param.args[0])) {
                            param.setResult(true);
                            logVerbose("system_server forced history whitelist for target: "
                                + param.args[0]);
                        }
                    }
                });

            XposedHelpers.findAndHookMethod(mediaControlClass, "isInMediaBlackList",
                String.class, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (isTargetPackage((String) param.args[0])) {
                            param.setResult(false);
                            logVerbose("system_server bypassed media blacklist for target: "
                                + param.args[0]);
                        }
                    }
                });

            logVerbose("system_server hook installed");
        } catch (Throwable t) {
            logError("system_server hook failed", t);
        }
    }

    // ---- Target player: observe original metadata without rewriting it ----
    private void hookTargetPlayer(XC_LoadPackage.LoadPackageParam lpparam) {
        logVerbose("target player loaded: " + lpparam.packageName);

        try {
            XposedHelpers.findAndHookMethod(
                "android.media.session.MediaSession", lpparam.classLoader,
                "setMetadata", MediaMetadata.class,
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        MediaMetadata oldMeta = (MediaMetadata) param.args[0];
                        if (oldMeta == null) return;

                        String title = oldMeta.getString(MediaMetadata.METADATA_KEY_TITLE);
                        String artist = oldMeta.getString(MediaMetadata.METADATA_KEY_ARTIST);
                        logVerbose("target setMetadata [" + lpparam.packageName + "]: "
                            + title + " / " + artist);
                    }
                });
            logVerbose("target player hook installed: " + lpparam.packageName);
        } catch (Throwable t) {
            logError("target player hook failed [" + lpparam.packageName + "]", t);
        }
    }

    // ---- SystemUI: make MediaMetadata always return lyickInfo ----
    private void hookSystemUI(XC_LoadPackage.LoadPackageParam lpparam) {
        logVerbose("SystemUI loaded; hooking MediaMetadata");

        try {
            // Hook containsKey("lyricInfo") → always true if metadata has title
            XposedHelpers.findAndHookMethod(
                android.media.MediaMetadata.class,
                "containsKey", String.class,
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        String key = (String) param.args[0];
                        if (!"lyricInfo".equals(key)) return;
                        MediaMetadata self = (MediaMetadata) param.thisObject;
                        if (self.getString(MediaMetadata.METADATA_KEY_TITLE) != null) {
                            param.setResult(true);
                        }
                    }
                });

            // Hook getString("lyricInfo") → return injected JSON
            XposedHelpers.findAndHookMethod(
                android.media.MediaMetadata.class,
                "getString", String.class,
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        String key = (String) param.args[0];
                        if (!"lyricInfo".equals(key)) return;
                        if (inGetString.get()) return; // avoid recursion

                        MediaMetadata self = (MediaMetadata) param.thisObject;
                        inGetString.set(true);
                        try {
                            String title = self.getString(MediaMetadata.METADATA_KEY_TITLE);
                            String artist = self.getString(MediaMetadata.METADATA_KEY_ARTIST);
                            if (title != null) {
                                String ly = buildLyricInfo(self, nvl(title, "?"), nvl(artist, "?"));
                                if (ly != null) {
                                    param.setResult(ly);
                                    logVerbose("SystemUI injected lyricInfo for: " + title);
                                }
                            }
                        } finally {
                            inGetString.set(false);
                        }
                    }
                });

            // Hook keySet() → add "lyricInfo" to the set
            XposedHelpers.findAndHookMethod(
                android.media.MediaMetadata.class,
                "keySet",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        @SuppressWarnings("unchecked")
                        Set<String> keys = (Set<String>) param.getResult();
                        if (keys == null) return;
                        // Only add if this looks like a music metadata
                        MediaMetadata self = (MediaMetadata) param.thisObject;
                        if (self.getString(MediaMetadata.METADATA_KEY_TITLE) != null) {
                            if (!keys.contains("lyricInfo")) {
                                keys = new HashSet<>(keys);
                                keys.add("lyricInfo");
                                param.setResult(keys);
                            }
                        }
                    }
                });

            Class<?> selectorClass = XposedHelpers.findClass(
                "com.oplus.systemui.media.controls.pipeline.MediaActionPrioritySelectorImpl",
                lpparam.classLoader);

            XposedHelpers.findAndHookMethod(selectorClass, "getLyricEntrance",
                String.class, new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        String pkg = (String) param.args[0];
                        if (!isTargetPackage(pkg)) return;

                        Object result = param.getResult();
                        int current = result instanceof Integer ? (Integer) result : 0;
                        if (current != 0) {
                            logVerbose("SystemUI lyricEntrance already available: " + current);
                            return;
                        }

                        int fallback = resolveLyricEntrance(param.thisObject);
                        param.setResult(fallback);
                        logVerbose("SystemUI forced lyricEntrance=" + fallback + " for " + pkg);
                    }
                });

            Class<?> seekBarViewModelClass = XposedHelpers.findClass(
                "com.android.systemui.media.controls.ui.viewmodel.SeekBarViewModel",
                lpparam.classLoader);
            Class<?> lyricDataClass = XposedHelpers.findClass(
                "com.android.systemui.media.controls.models.player.OplusMediaLyricData",
                lpparam.classLoader);

            XposedHelpers.findAndHookMethod(seekBarViewModelClass, "updateController",
                MediaController.class, lyricDataClass, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        MediaController controller = (MediaController) param.args[0];
                        pushSeekContext(controller != null ? controller.getPackageName() : null);
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        popSeekContext();
                    }
                });

            Class<?> seedlingControllerClass = XposedHelpers.findClass(
                "com.oplus.systemui.media.seedling.OplusMediaSeedlingController",
                lpparam.classLoader);

            XposedHelpers.findAndHookMethod(seedlingControllerClass, "executeSeekToAction",
                String.class, long.class, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        String playerId = (String) param.args[0];
                        pushSeekContext(resolveSeedlingPackage(param.thisObject, playerId));
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        popSeekContext();
                    }
                });

            XposedHelpers.findAndHookMethod(android.media.session.PlaybackState.class, "getActions",
                new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        String pkg = currentSeekContextPkg.get();
                        if (!isTargetPackage(pkg)) return;

                        Object result = param.getResult();
                        if (!(result instanceof Long)) return;

                        long actions = (Long) result;
                        if ((actions & ACTION_SEEK_TO) != 0L) return;

                        long patched = actions | ACTION_SEEK_TO;
                        param.setResult(patched);
                        logVerbose("SystemUI added ACTION_SEEK_TO for " + pkg);
                    }
                });

            logVerbose("SystemUI hook installed");
        } catch (Throwable t) {
            logError("SystemUI hook failed", t);
        }
    }

    private static int resolveLyricEntrance(Object selector) {
        try {
            Field field = selector.getClass().getDeclaredField("pkgLyricEntrance");
            field.setAccessible(true);
            Object value = field.get(selector);
            if (value instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<Object, Object> map = (Map<Object, Object>) value;
                int qqmusic = asInt(map.get(QQMUSIC_PKG));
                if (qqmusic != 0) return qqmusic;
                int netease = asInt(map.get(NETEASE_PKG));
                if (netease != 0) return netease;
            }
        } catch (Throwable t) {
            logError("SystemUI failed to read pkgLyricEntrance", t);
        }
        return FALLBACK_LYRIC_ENTRANCE;
    }

    private static int asInt(Object value) {
        return value instanceof Integer ? (Integer) value : 0;
    }

    private static boolean isTargetPackage(String pkg) {
        return TargetPackageStore.isTargetPackage(pkg);
    }

    private static String resolveSeedlingPackage(Object seedlingController, String playerId) {
        try {
            Object mediaClientsObj = getFieldValue(seedlingController, "mediaClients");
            if (!(mediaClientsObj instanceof Map)) return null;

            @SuppressWarnings("unchecked")
            Map<Object, Object> mediaClients = (Map<Object, Object>) mediaClientsObj;
            for (Map.Entry<Object, Object> entry : mediaClients.entrySet()) {
                Object client = entry.getValue();
                if (client == null) continue;

                Object mediaData = invokeNoArgs(client, "getMediaData");
                if (mediaData == null) continue;

                String currentPlayerId = (String) invokeNoArgs(mediaData, "getPlayerId");
                if (!playerId.equals(currentPlayerId)) continue;

                return (String) invokeNoArgs(mediaData, "getPackageName");
            }
        } catch (Throwable t) {
            logError("SystemUI resolve seedling package failed", t);
        }
        return null;
    }

    private static void pushSeekContext(String pkg) {
        currentSeekContextPkg.set(pkg);
    }

    private static void popSeekContext() {
        currentSeekContextPkg.remove();
    }

    private static Object getFieldValue(Object target, String fieldName) throws Exception {
        Field field = findField(target.getClass(), fieldName);
        field.setAccessible(true);
        return field.get(target);
    }

    private static Object invokeNoArgs(Object target, String methodName) throws Exception {
        Method method = findMethod(target.getClass(), methodName);
        method.setAccessible(true);
        return method.invoke(target);
    }

    private static Field findField(Class<?> clazz, String fieldName) throws NoSuchFieldException {
        Class<?> current = clazz;
        while (current != null) {
            try {
                return current.getDeclaredField(fieldName);
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        throw new NoSuchFieldException(fieldName);
    }

    private static Method findMethod(Class<?> clazz, String methodName) throws NoSuchMethodException {
        Class<?> current = clazz;
        while (current != null) {
            for (Method method : current.getDeclaredMethods()) {
                if (methodName.equals(method.getName()) && method.getParameterTypes().length == 0) {
                    return method;
                }
            }
            current = current.getSuperclass();
        }
        throw new NoSuchMethodException(methodName);
    }

    private static String buildLyricInfo(MediaMetadata meta, String title, String artist) {
        String existing = meta.getString("lyricInfo");
        if (existing != null && !existing.isEmpty()) return existing;

        String rawLrc = extractRawLrc(meta, title, artist);
        if (rawLrc == null || rawLrc.isEmpty()) return null;

        return "{\"lyric\":\"" + esc(rawLrc) + "\","
            + "\"songName\":\"" + esc(title) + "\","
            + "\"artist\":\"" + esc(artist) + "\"}";
    }

    private static String extractRawLrc(MediaMetadata meta, String title, String artist) {
        String lrc = firstNonEmpty(
            meta.getString("LYRICS_WHOLE"),
            meta.getString("ucar.media.metadata.LYRICS_WHOLE"));
        if (lrc != null) return lrc;

        return readLocalLrc(title, artist);
    }

    private static String readLocalLrc(String title, String artist) {
        String cacheKey = artist + "\n" + title;
        String cached = LRC_CACHE.get(cacheKey);
        if (cached != null) return NO_LRC.equals(cached) ? null : cached;

        for (String dir : LRC_DIRS) {
            for (String candidate : buildLrcCandidates(title, artist)) {
                File file = new File(dir, candidate);
                String text = readTextIfExists(file);
                if (text != null) {
                    LRC_CACHE.put(cacheKey, text);
                    logVerbose("Loaded local LRC: " + file.getAbsolutePath());
                    return text;
                }
            }
        }

        LRC_CACHE.put(cacheKey, NO_LRC);
        return null;
    }

    private static String[] buildLrcCandidates(String title, String artist) {
        String safeTitle = sanitizeFileName(title);
        String safeArtist = sanitizeFileName(artist);
        return new String[] {
            safeArtist + " - " + safeTitle + ".lrc",
            safeTitle + " - " + safeArtist + ".lrc",
            safeTitle + ".lrc",
            safeArtist + "/" + safeTitle + ".lrc"
        };
    }

    private static String readTextIfExists(File file) {
        if (!file.isFile()) return null;

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[4096];
            int read;
            while ((read = reader.read(buf)) != -1) {
                sb.append(buf, 0, read);
            }
            return sb.toString();
        } catch (Throwable t) {
            logError("Failed reading LRC " + file, t);
            return null;
        }
    }

    private static void logVerbose(String message) {
        if (VERBOSE_LOG) {
            XposedBridge.log("[LrcHook] " + message);
        }
    }

    private static void logError(String message, Throwable t) {
        XposedBridge.log("[LrcHook] " + message + ": " + t);
    }

    private static String firstNonEmpty(String... values) {
        for (String value : values) {
            if (!isEmpty(value)) return value;
        }
        return null;
    }

    private static boolean isEmpty(String value) {
        return value == null || value.isEmpty();
    }

    private static String sanitizeFileName(String value) {
        if (value == null) return "";
        String sanitized = value;
        for (String ch : Arrays.asList("\\", "/", ":", "*", "?", "\"", "<", ">", "|")) {
            sanitized = sanitized.replace(ch, "_");
        }
        return sanitized.trim();
    }

    private static String nvl(String s, String def) {
        return (s != null && !s.isEmpty()) ? s : def;
    }

    private static String esc(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':  sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n");  break;
                case '\r': sb.append("\\r");  break;
                case '\t': sb.append("\\t");  break;
                default:   sb.append(c);
            }
        }
        return sb.toString();
    }
}
