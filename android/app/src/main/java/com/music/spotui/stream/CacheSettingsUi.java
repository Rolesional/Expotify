/*
 * Spotishit - an open music player framework.
 * Copyright (C) 2026 Spotishit contributors. Portions are derived from the
 * upstream projects listed in NOTICE.md, whose authors retain their copyright.
 *
 * This file is part of Spotishit and is distributed under the terms of the
 * GNU Affero General Public License version 3. See LICENSE and NOTICE.md in
 * the project root. Spotishit is not affiliated with, endorsed by, or
 * sponsored by any music streaming service.
 */
package com.music.spotui.stream;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.music.spotui.cache.CacheSettings;
import com.music.spotui.cache.PlaybackCache;
import java.util.ArrayList;
import java.util.List;

/**
 * The "Playback cache" group of Settings > Data and storage: a meter of the space in use against
 * the limit, the limit itself (automatic by default, see CacheSettings), the predictive cache
 * switches and an action that clears the cache. Downloaded songs are not part of the cache and are
 * never shown, counted or removed here.
 */
final class CacheSettingsUi {

    private CacheSettingsUi() { }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** The views that [refresh] fills in once the cache has been measured. */
    private static final class Meter {
        TextView used, songs, limit;
        View fill;
        FrameLayout bar;
    }

    static void append(Context context, LinearLayout content) {
        SettingsKit.header(content, "Playback cache");
        Meter meter = new Meter();
        SettingsKit.block(content, meter(context, meter));
        // The master switch of the cache (the old "Persistent Spotify cache" row). Off: nothing is
        // kept on disk and every song streams again when it plays.
        android.content.SharedPreferences prefs = context.getSharedPreferences("settings_prefs", 0);
        SettingsKit.switchRow(content, null, "Cache songs on this phone", "Off: songs stream every time",
                prefs.getBoolean("spotify_playback_cache_enabled", true),
                (button, checked) -> prefs.edit().putBoolean("spotify_playback_cache_enabled", checked).apply());
        meter.limit = SettingsKit.row(content, null, "Cache limit", "", () -> chooseLimit(context, () -> refresh(context, meter)));
        SettingsKit.switchRow(content, null, "Smart caching", "Prepare the songs you are likely to play",
                CacheSettings.INSTANCE.smartPrefetch(context),
                (button, checked) -> CacheSettings.INSTANCE.setSmartPrefetch(context, checked));
        SettingsKit.switchRow(content, null, "Keep favourites whole on Wi-Fi", "",
                CacheSettings.INSTANCE.deepCacheFavorites(context),
                (button, checked) -> CacheSettings.INSTANCE.setDeepCacheFavorites(context, checked));
        SettingsKit.switchRow(content, null, "Whole songs on mobile data", "Off: only the first seconds",
                CacheSettings.INSTANCE.cellularFullTracks(context),
                (button, checked) -> CacheSettings.INSTANCE.setCellularFullTracks(context, checked));
        SettingsKit.group(content);
        SettingsKit.action(content, null, "Clear playback cache", SettingsKit.DANGER, () -> confirmClear(context, () -> refresh(context, meter)));
        SettingsKit.footer(content, "Downloads are kept separately and never removed by the cache.");
        refresh(context, meter);
    }

    /** The meter: the space in use and the limit, a bar, and the number of songs and free space. */
    private static View meter(Context context, Meter meter) {
        LinearLayout block = new LinearLayout(context);
        block.setOrientation(LinearLayout.VERTICAL);
        int side = SettingsKit.dp(context, SettingsKit.INSET);
        block.setPadding(side, SettingsKit.dp(context, 14), side, SettingsKit.dp(context, 14));
        meter.used = SettingsKit.text(context, "…", 22, 2, SettingsKit.TEXT);
        block.addView(meter.used, new LinearLayout.LayoutParams(-1, -2));
        meter.bar = new FrameLayout(context);
        meter.bar.setBackground(SettingsKit.round(context, 0xff3a3a3c, 3));
        meter.bar.setClipToOutline(true);
        meter.fill = new View(context);
        meter.fill.setBackground(SettingsKit.round(context, 0xffffffff, 3));
        meter.bar.addView(meter.fill, new FrameLayout.LayoutParams(0, -1));
        LinearLayout.LayoutParams barSize = new LinearLayout.LayoutParams(-1, SettingsKit.dp(context, 6));
        barSize.topMargin = SettingsKit.dp(context, 10);
        block.addView(meter.bar, barSize);
        meter.songs = SettingsKit.text(context, "", 13, 0, SettingsKit.MUTED);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-1, -2);
        gap.topMargin = SettingsKit.dp(context, 8);
        block.addView(meter.songs, gap);
        return block;
    }

    private static void refresh(Context context, Meter meter) {
        Context app = context.getApplicationContext();
        new Thread(() -> {
            PlaybackCache.Usage used = PlaybackCache.INSTANCE.usage(app);
            long total = used.getTotalBytes();
            long limit = CacheSettings.INSTANCE.limitBytes(app);
            long effective = CacheSettings.INSTANCE.effectiveLimitBytes(app, total);
            boolean automatic = CacheSettings.INSTANCE.isAutomatic(app);
            CacheSettings.Volume volume = CacheSettings.INSTANCE.volume(app);
            MAIN.post(() -> {
                if (!meter.used.isAttachedToWindow() && meter.used.getParent() == null) return;
                meter.used.setText(CacheSettings.INSTANCE.format(total) + " " + Lang.t("of") + " " + CacheSettings.INSTANCE.format(effective));
                float share = effective > 0 ? Math.min(1f, (float) total / (float) effective) : 0f;
                meter.bar.post(() -> {
                    FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) meter.fill.getLayoutParams();
                    params.width = total <= 0 ? 0 : Math.max(SettingsKit.dp(context, 6), Math.round(meter.bar.getWidth() * share));
                    meter.fill.setLayoutParams(params);
                });
                meter.songs.setText(used.getSongs() + " " + Lang.t("songs") + " · " + CacheSettings.INSTANCE.format(volume.getFreeBytes()) + " " + Lang.t("free"));
                String value = (automatic ? Lang.t("Automatic") + " · " : "") + CacheSettings.INSTANCE.format(limit);
                Lang.setText(meter.limit, value);
                View row = (View) meter.limit.getParent();
                if (row != null) row.setContentDescription(Lang.t("Cache limit") + ", " + value);
            });
        }, "spotishit-cache-usage").start();
    }

    private static void chooseLimit(Context context, Runnable done) {
        Context app = context.getApplicationContext();
        new Thread(() -> {
            long used = PlaybackCache.INSTANCE.usage(app).getTotalBytes();
            long max = CacheSettings.INSTANCE.maxSelectableBytes(app, used);
            long current = CacheSettings.INSTANCE.limitBytes(app);
            boolean automatic = CacheSettings.INSTANCE.isAutomatic(app);
            long suggested = CacheSettings.INSTANCE.automaticLimitBytes(CacheSettings.INSTANCE.volume(app), used);
            MAIN.post(() -> showLimitDialog(context, max, current, automatic, suggested, done));
        }, "spotishit-cache-limit").start();
    }

    /**
     * Offers "Automatic" first (the limit follows the free space, see CacheSettings), then the
     * fixed limits that fit on the device, plus the current one if it no longer fits.
     */
    private static void showLimitDialog(Context context, long max, long current, boolean automatic, long suggested, Runnable done) {
        List<Long> values = new ArrayList<>();
        for (long gb : CacheSettings.INSTANCE.getCHOICES_GB()) {
            long bytes = gb * CacheSettings.GB;
            if (bytes <= max || (!automatic && bytes == current)) values.add(bytes);
        }
        if (!automatic && !values.contains(current)) values.add(current);
        java.util.Collections.sort(values);
        String[] labels = new String[values.size() + 1];
        labels[0] = Lang.t("Automatic") + " (" + CacheSettings.INSTANCE.format(suggested) + " " + Lang.t("now") + ")";
        int checked = 0;
        for (int i = 0; i < values.size(); i++) {
            long bytes = values.get(i);
            String label = CacheSettings.INSTANCE.format(bytes);
            if (bytes > max) label += " · " + Lang.t("more than fits now");
            labels[i + 1] = label;
            if (!automatic && bytes == current) checked = i + 1;
        }
        AlertDialog.Builder dialog = new AlertDialog.Builder(context);
        Lang.title(dialog, "Cache limit");
        dialog.setSingleChoiceItems(labels, checked, (d, which) -> {
            if (which == 0) {
                CacheSettings.INSTANCE.useAutomaticLimit(context);
            } else {
                CacheSettings.INSTANCE.setLimitBytes(context, values.get(which - 1));
            }
            d.dismiss();
            done.run();
        });
        Lang.positive(dialog, "Cancel", null);
        dialog.show();
    }

    private static void confirmClear(Context context, Runnable done) {
        CheckBox history = new CheckBox(context);
        history.setText(Lang.t("Also forget what the cache learned about my listening"));
        int pad = PlaybackSetupUi.dp(context, 20);
        history.setPadding(pad / 2, pad / 2, pad, 0);
        AlertDialog.Builder dialog = new AlertDialog.Builder(context);
        Lang.title(dialog, "Clear playback cache?");
        Lang.message(dialog, "Cached songs are removed and will stream again when played. Downloaded songs are kept.");
        dialog.setView(history);
        Lang.positive(dialog, "Clear", (d, which) -> {
            Context app = context.getApplicationContext();
            boolean forget = history.isChecked();
            new Thread(() -> {
                PlaybackCache.INSTANCE.clear(app, forget);
                MAIN.post(done);
            }, "spotishit-cache-clear").start();
        });
        dialog.setNegativeButton(Lang.t("Cancel"), null);
        dialog.show();
    }
}
