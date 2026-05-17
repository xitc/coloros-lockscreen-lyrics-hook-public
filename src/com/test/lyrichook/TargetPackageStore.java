package com.test.lyrichook;

import android.os.Environment;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

final class TargetPackageStore {

    private static final String MODULE_PKG = "com.test.lyrichook";
    private static final Set<String> DEFAULT_TARGET_PKGS = Collections.unmodifiableSet(
        new LinkedHashSet<String>());
    private static final File CONFIG_FILE = new File(
        Environment.getExternalStorageDirectory(),
        "Android/media/" + MODULE_PKG + "/targets.txt");

    private static long cachedLastModified = Long.MIN_VALUE;
    private static Set<String> cachedPackages = DEFAULT_TARGET_PKGS;

    private TargetPackageStore() {}

    static synchronized boolean isTargetPackage(String pkg) {
        return pkg != null && getTargetPackages().contains(pkg);
    }

    static synchronized Set<String> getTargetPackages() {
        long lastModified = CONFIG_FILE.isFile() ? CONFIG_FILE.lastModified() : -1L;
        if (lastModified == cachedLastModified) {
            return new LinkedHashSet<>(cachedPackages);
        }

        LinkedHashSet<String> loaded = loadPackagesFromDisk();
        if (loaded.isEmpty()) {
            loaded.addAll(DEFAULT_TARGET_PKGS);
        }

        cachedPackages = Collections.unmodifiableSet(loaded);
        cachedLastModified = lastModified;
        return new LinkedHashSet<>(cachedPackages);
    }

    static synchronized LinkedHashSet<String> getPackagesForUi() {
        return new LinkedHashSet<>(getTargetPackages());
    }

    static synchronized void savePackages(Set<String> packages) throws IOException {
        LinkedHashSet<String> normalized = normalizePackages(packages);

        File parent = CONFIG_FILE.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Failed to create config directory: " + parent);
        }

        try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(
                new FileOutputStream(CONFIG_FILE, false), StandardCharsets.UTF_8))) {
            for (String pkg : normalized) {
                writer.write(pkg);
                writer.newLine();
            }
        }

        if (parent != null) {
            parent.setReadable(true, false);
            parent.setExecutable(true, false);
        }
        CONFIG_FILE.setReadable(true, false);

        cachedLastModified = Long.MIN_VALUE;
        cachedPackages = DEFAULT_TARGET_PKGS;
        getTargetPackages();
    }

    static synchronized void resetToDefault() throws IOException {
        savePackages(DEFAULT_TARGET_PKGS);
    }

    static String getConfigPath() {
        return CONFIG_FILE.getAbsolutePath();
    }

    static boolean isValidPackageName(String pkg) {
        if (pkg == null) return false;
        return pkg.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+");
    }

    private static LinkedHashSet<String> loadPackagesFromDisk() {
        LinkedHashSet<String> result = new LinkedHashSet<>();
        if (!CONFIG_FILE.isFile()) return result;

        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new FileInputStream(CONFIG_FILE), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String pkg = sanitizePackageName(line);
                if (isValidPackageName(pkg)) {
                    result.add(pkg);
                }
            }
        } catch (Throwable ignored) {
            result.clear();
        }
        return result;
    }

    private static LinkedHashSet<String> normalizePackages(Set<String> packages) {
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        if (packages != null) {
            for (String pkg : packages) {
                String sanitized = sanitizePackageName(pkg);
                if (isValidPackageName(sanitized)) {
                    normalized.add(sanitized);
                }
            }
        }
        if (normalized.isEmpty()) {
            normalized.addAll(DEFAULT_TARGET_PKGS);
        }
        return normalized;
    }

    private static String sanitizePackageName(String value) {
        if (value == null) return "";
        return value.trim();
    }
}
