package com.test.lyrichook;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;

public class SettingsActivity extends Activity {

    private static final int COLOR_BACKGROUND = Color.parseColor("#F4F1EA");
    private static final int COLOR_SURFACE = Color.parseColor("#FFFDF8");
    private static final int COLOR_SURFACE_ALT = Color.parseColor("#EEE6D8");
    private static final int COLOR_TEXT = Color.parseColor("#1E1A16");
    private static final int COLOR_MUTED = Color.parseColor("#6B6258");
    private static final int COLOR_ACCENT = Color.parseColor("#C65A2E");
    private static final int COLOR_ACCENT_TEXT = Color.WHITE;
    private static final int COLOR_BORDER = Color.parseColor("#D7CABB");

    private final LinkedHashSet<String> packages = new LinkedHashSet<>();
    private final List<AppEntry> appEntries = new ArrayList<>();

    private EditText packageInput;
    private LinearLayout packageListContainer;
    private LinearLayout installedAppsContainer;
    private TextView emptyStateView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        packages.addAll(TargetPackageStore.getPackagesForUi());
        loadInstalledApps();
        setTitle("LRC Hook Config");
        setContentView(buildContentView());
        renderPackageList();
        renderInstalledApps();
    }

    private View buildContentView() {
        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.setBackgroundColor(COLOR_BACKGROUND);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(18);
        root.setPadding(padding, padding, padding, padding);
        scrollView.addView(root, new ScrollView.LayoutParams(
            ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        LinearLayout hero = createCard();
        root.addView(hero);

        TextView title = new TextView(this);
        title.setText("Player Package Selector");
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        title.setTextColor(COLOR_TEXT);
        hero.addView(title);

        hero.addView(makeParagraph(
            "No player package is preselected. Add the ones you actually want to support.", false));
        hero.addView(makeParagraph(
            "After saving, also check the same package in LSPosed scope and restart that player process.", false));

        TextView path = makeParagraph("Config file: " + TargetPackageStore.getConfigPath(), true);
        path.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        hero.addView(path);

        LinearLayout manualCard = createCard();
        LinearLayout.LayoutParams manualParams = cardParams();
        manualParams.topMargin = dp(14);
        root.addView(manualCard, manualParams);

        manualCard.addView(makeSectionTitle("Add Manually"));

        LinearLayout inputRow = new LinearLayout(this);
        inputRow.setOrientation(LinearLayout.HORIZONTAL);
        inputRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rowParams.topMargin = dp(10);
        manualCard.addView(inputRow, rowParams);

        packageInput = new EditText(this);
        packageInput.setHint("com.example.player");
        packageInput.setSingleLine(true);
        packageInput.setInputType(InputType.TYPE_CLASS_TEXT);
        packageInput.setTextColor(COLOR_TEXT);
        packageInput.setHintTextColor(COLOR_MUTED);
        packageInput.setBackgroundColor(COLOR_SURFACE_ALT);
        packageInput.setPadding(dp(12), dp(12), dp(12), dp(12));
        LinearLayout.LayoutParams inputParams = new LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        inputRow.addView(packageInput, inputParams);

        Button addButton = createAccentButton("Add");
        LinearLayout.LayoutParams addParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        addParams.leftMargin = dp(8);
        inputRow.addView(addButton, addParams);
        addButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                addPackageFromInput();
            }
        });

        TextView selectedTitle = makeSectionTitle("Selected Packages");
        LinearLayout.LayoutParams selectedTitleParams = sectionTitleParams();
        selectedTitleParams.topMargin = dp(16);
        manualCard.addView(selectedTitle, selectedTitleParams);

        emptyStateView = makeParagraph("Nothing selected yet.", false);
        emptyStateView.setTextColor(COLOR_MUTED);
        manualCard.addView(emptyStateView, sectionBodyParams());

        packageListContainer = new LinearLayout(this);
        packageListContainer.setOrientation(LinearLayout.VERTICAL);
        manualCard.addView(packageListContainer, fullWidthWrapContent());

        LinearLayout footerActions = new LinearLayout(this);
        footerActions.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        footerParams.topMargin = dp(12);
        manualCard.addView(footerActions, footerParams);

        Button resetButton = createSecondaryButton("Clear All");
        footerActions.addView(resetButton);
        resetButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                resetToDefault();
            }
        });

        LinearLayout pickerCard = createCard();
        LinearLayout.LayoutParams pickerParams = cardParams();
        pickerParams.topMargin = dp(14);
        root.addView(pickerCard, pickerParams);

        pickerCard.addView(makeSectionTitle("Installed Apps"));
        pickerCard.addView(makeParagraph(
            "Tap Add on a launchable app to include its package in the whitelist.", false));

        installedAppsContainer = new LinearLayout(this);
        installedAppsContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams pickerBodyParams = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pickerBodyParams.topMargin = dp(10);
        pickerCard.addView(installedAppsContainer, pickerBodyParams);

        return scrollView;
    }

    private void addPackageFromInput() {
        String pkg = packageInput.getText().toString().trim();
        if (!TargetPackageStore.isValidPackageName(pkg)) {
            showToast("Invalid package name");
            return;
        }
        if (!packages.add(pkg)) {
            showToast("Package already exists");
            return;
        }
        packageInput.setText("");
        persistPackages("Saved");
    }

    private void resetToDefault() {
        try {
            TargetPackageStore.resetToDefault();
            packages.clear();
            packages.addAll(TargetPackageStore.getPackagesForUi());
            renderPackageList();
            renderInstalledApps();
            showToast("Cleared");
        } catch (IOException e) {
            showToast("Save failed: " + e.getMessage());
        }
    }

    private void persistPackages(String successMessage) {
        try {
            TargetPackageStore.savePackages(packages);
            packages.clear();
            packages.addAll(TargetPackageStore.getPackagesForUi());
            renderPackageList();
            renderInstalledApps();
            showToast(successMessage);
        } catch (IOException e) {
            showToast("Save failed: " + e.getMessage());
        }
    }

    private void renderPackageList() {
        packageListContainer.removeAllViews();
        emptyStateView.setVisibility(packages.isEmpty() ? View.VISIBLE : View.GONE);
        for (final String pkg : packages) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundColor(COLOR_SURFACE_ALT);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));

            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowParams.topMargin = dp(8);

            TextView pkgView = new TextView(this);
            pkgView.setText(pkg);
            pkgView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            pkgView.setTypeface(Typeface.MONOSPACE);
            pkgView.setTextColor(COLOR_TEXT);
            LinearLayout.LayoutParams pkgParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            row.addView(pkgView, pkgParams);

            Button removeButton = createSecondaryButton("Remove");
            row.addView(removeButton);
            removeButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    packages.remove(pkg);
                    persistPackages("Saved");
                }
            });

            packageListContainer.addView(row, rowParams);
        }
    }

    private void renderInstalledApps() {
        installedAppsContainer.removeAllViews();
        for (final AppEntry entry : appEntries) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackgroundColor(COLOR_SURFACE_ALT);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));

            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rowParams.topMargin = dp(8);

            ImageView iconView = new ImageView(this);
            iconView.setImageDrawable(entry.icon);
            LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(dp(22), dp(22));
            row.addView(iconView, iconParams);

            LinearLayout textColumn = new LinearLayout(this);
            textColumn.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            textParams.leftMargin = dp(10);
            row.addView(textColumn, textParams);

            TextView labelView = new TextView(this);
            labelView.setText(entry.label);
            labelView.setTextColor(COLOR_TEXT);
            labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            labelView.setTypeface(Typeface.DEFAULT_BOLD);
            textColumn.addView(labelView);

            TextView pkgView = new TextView(this);
            pkgView.setText(entry.packageName);
            pkgView.setTextColor(COLOR_MUTED);
            pkgView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            pkgView.setTypeface(Typeface.MONOSPACE);
            textColumn.addView(pkgView);

            Button actionButton = packages.contains(entry.packageName)
                ? createSecondaryButton("Added")
                : createAccentButton("Add");
            actionButton.setEnabled(!packages.contains(entry.packageName));
            row.addView(actionButton);
            actionButton.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (packages.add(entry.packageName)) {
                        persistPackages("Saved");
                    }
                }
            });

            installedAppsContainer.addView(row, rowParams);
        }
    }

    private void loadInstalledApps() {
        PackageManager packageManager = getPackageManager();
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> launchables = packageManager.queryIntentActivities(intent, 0);
        LinkedHashSet<String> seenPackages = new LinkedHashSet<>();
        for (ResolveInfo info : launchables) {
            if (info.activityInfo == null || info.activityInfo.applicationInfo == null) continue;
            ApplicationInfo appInfo = info.activityInfo.applicationInfo;
            if ((appInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;

            String packageName = appInfo.packageName;
            if (!seenPackages.add(packageName)) continue;

            CharSequence labelCs = info.loadLabel(packageManager);
            Drawable icon = info.loadIcon(packageManager);
            String label = labelCs != null ? labelCs.toString() : packageName;
            appEntries.add(new AppEntry(label, packageName, icon));
        }

        Collections.sort(appEntries, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry left, AppEntry right) {
                int labelCompare = left.label.compareToIgnoreCase(right.label);
                return labelCompare != 0 ? labelCompare
                    : left.packageName.compareToIgnoreCase(right.packageName);
            }
        });
    }

    private LinearLayout createCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundColor(COLOR_SURFACE);
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        return card;
    }

    private Button createAccentButton(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextColor(COLOR_ACCENT_TEXT);
        button.setBackgroundColor(COLOR_ACCENT);
        return button;
    }

    private Button createSecondaryButton(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextColor(COLOR_TEXT);
        button.setBackgroundColor(COLOR_SURFACE_ALT);
        return button;
    }

    private TextView makeSectionTitle(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setTextColor(COLOR_TEXT);
        return view;
    }

    private TextView makeParagraph(String text, boolean monospace) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        view.setTextColor(COLOR_MUTED);
        if (monospace) {
            view.setTypeface(Typeface.MONOSPACE);
        }
        view.setLayoutParams(sectionBodyParams());
        return view;
    }

    private LinearLayout.LayoutParams cardParams() {
        return new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams fullWidthWrapContent() {
        return new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams sectionTitleParams() {
        return new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams sectionBodyParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(6);
        return params;
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }

    private void showToast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private static final class AppEntry {
        final String label;
        final String packageName;
        final Drawable icon;

        AppEntry(String label, String packageName, Drawable icon) {
            this.label = label;
            this.packageName = packageName;
            this.icon = icon;
        }
    }
}
