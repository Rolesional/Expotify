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

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.provider.Settings;
import android.text.format.DateUtils;
import android.widget.LinearLayout;

import com.music.spotui.releases.NewReleases;
import com.music.spotui.releases.ReleaseCheck;
import com.music.spotui.update.AppNotice;
import com.music.spotui.update.AppNoticeKind;

/**
 * Settings > Account > New releases: the switch for new-release notifications, a hint when the
 * system blocks Spotishit's notifications, and a manual check with the result of the last one.
 */
final class NewReleaseSettings {
    private NewReleaseSettings() { }

    static final String TITLE = "New releases";

    /** Artists checked by "Check now", more than a background run because the listener is waiting for it. */
    private static final int MANUAL_BUDGET = 60;

    private static boolean checking;

    /** The line under the New releases row on the Account page. */
    static String summary(Context c) {
        if (!NewReleases.enabled(c)) return "Off";
        if (!NewReleases.canNotify(c)) return "On · notifications are blocked";
        return "On · albums, singles and EPs from artists you follow";
    }

    static void page(Context c, SoundSettings.Host host, String parent) {
        host.open(TITLE, parent, () -> {
            LinearLayout content = host.content();
            Runnable redo = () -> TuneUi.again(host, () -> page(c, host, parent));
            SoundSettings.hero(c, content, SoundIcons.BELL, "New releases",
                    "Get a notification when an artist you follow puts out new music.");

            boolean on = NewReleases.enabled(c);
            SoundSettings.switchRow(c, content, SoundIcons.BELL, "Notify me about new releases",
                    "Albums, singles and EPs from artists you follow", on, (b, value) -> {
                        NewReleases.setEnabled(c, value);
                        b.post(redo);
                    });
            if (on && !NewReleases.canNotify(c)) {
                SoundSettings.navRow(c, content, SoundIcons.INFO, "Allow notifications",
                        "Notifications are off for Spotishit. Tap to turn them on.", () -> openNotificationSettings(c));
            }

            SoundSettings.group(c, content, "Checking");
            SoundSettings.navRow(c, content, SoundIcons.SEARCH, "Check now", checking ? "Checking…" : lastCheck(c), () -> {
                if (checking) return;
                checking = true;
                AppNotice.show(c, Lang.t("Checking for new releases…"));
                redo.run();
                NewReleases.checkNow(c, MANUAL_BUDGET, result -> {
                    checking = false;
                    report(c, result);
                    redo.run();
                });
            });
            SoundSettings.hint(c, content, "Spotishit checks about twice a day while the phone has a connection, a group of artists at a time, "
                    + "so each artist you follow is checked at least once a day. The first check of an artist only notes the music they already have; "
                    + "after that, releases from the last three weeks are announced once. Artists you follow in Spotishit count too.");
        });
    }

    /** "Last checked 2 hours ago · 120 artists you follow", or a note that no check has run. */
    private static String lastCheck(Context c) {
        long last = NewReleases.lastRun(c);
        if (last <= 0) return "Not checked yet";
        int followed = NewReleases.followedCount(c);
        long now = System.currentTimeMillis();
        StringBuilder text = new StringBuilder(Lang.t("Last checked")).append(' ').append(now - last < DateUtils.MINUTE_IN_MILLIS
                ? Lang.t("just now")
                : DateUtils.getRelativeTimeSpanString(last, now, DateUtils.MINUTE_IN_MILLIS));
        text.append(" · ").append(followed == 1 ? Lang.t("1 artist you follow") : Lang.t("{} artists you follow").replace("{}", String.valueOf(followed)));
        return text.toString();
    }

    private static void report(Context c, ReleaseCheck result) {
        if (result.getError() != null) {
            AppNotice.show(c, result.getError(), AppNoticeKind.WARNING);
        } else if (result.getFollowed() == 0) {
            AppNotice.show(c, Lang.t("You don't follow any artists yet"));
        } else if (result.getFound().isEmpty()) {
            AppNotice.show(c, Lang.t("No new releases from the {} artists checked").replace("{}", String.valueOf(result.getChecked())));
        } else {
            int count = result.getFound().size();
            AppNotice.show(c, count == 1 ? Lang.t("Found 1 new release") : Lang.t("Found {} new releases").replace("{}", String.valueOf(count)),
                    AppNoticeKind.SUCCESS);
        }
    }

    private static void openNotificationSettings(Context c) {
        Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, c.getPackageName())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            c.startActivity(intent);
        } catch (Exception e) {
            c.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + c.getPackageName()))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }
}
