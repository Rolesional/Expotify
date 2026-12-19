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

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Shows the notes for this release once as a full-screen themed page. */
public final class WhatsNew {
    static final String VERSION = "1.4.8";
    static final String SINCE = "2.0.1";
    static final String SOURCE_URL = "https://github.com/Rolesional/Expotify";
    private static final String PREFS = "spotishit_whats_new";
    private static final String SHOWN_VERSION = "shown_version";
    private static final int BG = 0xff182225, SURFACE = 0xff202b2f, RAISED = 0xff2b363a, TEXT = 0xffc8ecfa, TEXT2 = 0xff829aa5, HIGH = 0xffff5364;

    static final String[] LOSSLESS_PERKS = {
        "Lossless FLAC and ALAC playback, up to 24-bit / 192 kHz Hi-Res",
        "Six lossless extensions: Ak1ra, Cyan, Lossless FLAC, ARCOD, Monochrome and SpotiFLAC",
        "New installs set all six up on first start, in the best order; everyone else adds them from the store's Lossless tab with one tap",
        "Every lossless song is checked as it plays: Spotishit decodes the FLAC and reads its spectrum, so a file made from an MP3 is caught",
        "Clear verdicts in Now Playing: Lossless verified, Hi-Res verified, Upsampled or Likely from a lossy file",
        "Now Playing shows the source, format, bit depth and sample rate, for example Cyan · FLAC · 16-bit/44.1 kHz",
        "Lossless sources are asked together, so a lossless song starts fast and no single source gets overloaded",
        "If a source has a hiccup mid-song, Spotishit moves to another lossless source on its own",
        "Choosing Lossless with no lossless source installed takes you straight to the Lossless tab"
    };

    static final String[] DOWNLOAD_PERKS = {
        "Downloads save real lossless FLAC and ALAC files, and Lossless is the new default",
        "Every lossless source is asked before a compressed file is accepted",
        "Find the best quality: ask every lossless source and keep the best file",
        "Lossless copies: swap songs you saved as MP3 or AAC for lossless versions",
        "Songs that aren't found right away are tried again automatically, until a lossless file comes through",
        "Every download is checked: the right recording, the right length, and real lossless audio",
        "Download whole playlists, Liked Songs and albums, and Keep it downloaded keeps them in sync",
        "Stop means stop: songs being saved stop at once, and kept playlists pause until you resume",
        "The Downloads page shows where each song came from and whether its quality was verified"
    };

    static final String[] STORE_PERKS = {
        "A brand-new extension store with Discover, Lossless, Search, Order and Installed tabs",
        "New extensions: Ak1ra, Cyan, ARCOD, JioSaavn, Tidal, Qobuz, Home Server (WebDAV) and Live radio",
        "Top charts show what other listeners really install",
        "Full Orpheon support: their blocks on Home, Search, menus and the player, with settings and sign-in pages",
        "Put as many sources in your play and download order as you like, per quality",
        "Spotishit measures each source on your phone and recommends a faster order",
        "Browser checks run quietly in the background, and only the extension you're using can show a warning",
        "Busy sources are paced and given a break automatically, so they keep working for you"
    };

    static final String[][] SECTIONS = {
        {"⚡", "Faster and lighter",
            "The app is about 30 % smaller: 24 MB instead of 35 MB",
            "Uses far less memory: Home went from about 240 MB to 160 MB",
            "Animations are twice as snappy across the whole app",
            "No more \"not responding\" when you tap play right after opening the app",
            "Songs on screen are prepared ahead on Wi-Fi, so taps start sooner",
            "Search answers faster",
            "The phone stays cooler during long sessions"},
        {"🎬", "Now Playing",
            "Best part: one tap jumps to the most-replayed moment of a song",
            "Song and Video: switch to the music video right over the cover",
            "Lyrics under the cover, lit word by word",
            "A new Speed and pitch card with Reverb and an 18 dB Bass boost tuned for phone speakers",
            "AI karaoke: remove the vocals on your phone and sing along",
            "Previews: swipe through new songs picked from what you're playing and what you love",
            "Bit-perfect output to USB DACs",
            "A redesigned Now Playing menu"},
        {"🎤", "Lyrics",
            "Studio lyrics: word-by-word sweep with glow, backing vocals and duets",
            "Lyrics translation and Genius song meanings",
            "Many more lyrics sources, so more songs have synced lyrics",
            "Fine-tune the timing of any song's lyrics",
            "Keep the screen on while lyrics play",
            "A redesigned lyrics sheet"},
        {"🎨", "Make it yours",
            "A new Customize editor with a live preview of your own phone",
            "Midnight Iris is the new default, plus 11 new colour palettes and Catppuccin, Dracula and Nord",
            "Vibes: falling effects, hanging decorations, button styles and fun tap animations",
            "A widget studio with 8 looks, synced lyrics on your home screen and better sizes"},
        {"📻", "More to listen to",
            "Live radio with its own page and a Search tile",
            "Free audiobooks",
            "A new podcast player, with ad breaks inside episodes skipped",
            "Replay: your listening year in review",
            "Scrobbling to Last.fm and ListenBrainz",
            "Automix blends one song into the next, and a list can stop after its last song"},
        {"📚", "Library and sharing",
            "Edit a playlist's cover, and edit playlists with a long press",
            "Likes work offline and sync later",
            "Spotify Codes for sharing songs",
            "Cast to Chromecast",
            "New release notifications from artists you follow",
            "Back up your settings to Google Drive, and a Quick Settings tile"},
        {"⌚", "Every screen",
            "Wear OS: control your music from your watch",
            "Tablet, foldable and landscape layouts",
            "Lock screen covers appear right away after a skip"},
        {"⚙️", "Settings",
            "A redesigned Settings with clean line icons",
            "Search every setting",
            "Fewer screens, each in one place"},
    };

    static final String[] AUTO_STEPS = {
        "Open Android Auto settings on your phone and tap Version 10 times",
        "Tap ⋮ → Developer settings and turn on Unknown sources",
        "Connect to your car and pick Spotishit from the app list"
    };

    private final Activity activity;
    private final Typeface regular, bold, heavy;
    private Dialog dialog;

    private WhatsNew(Activity a) {
        activity = a;
        regular = PlaybackSettingsUi.font(a, 0);
        bold = PlaybackSettingsUi.font(a, 1);
        heavy = PlaybackSettingsUi.font(a, 2);
    }

    static boolean due(Context context) {
        return false;
    }

    public static void show(Activity activity) {
        // Startup release-notes popup disabled.
    }

    @SuppressWarnings("unused")
    private static void showLegacy(Activity activity) {
        try {
            if (!due(activity)) return;
            activity.getWindow().getDecorView().postDelayed(() -> {
                try {
                    if (activity.isFinishing() || activity.isDestroyed() || !due(activity)) return;
                    new WhatsNew(activity).open();
                    activity.getSharedPreferences(PREFS, 0).edit().putString(SHOWN_VERSION, VERSION).apply();
                } catch (Throwable error) {
                    Log.w("WhatsNew", "unavailable " + error);
                }
            }, 700);
        } catch (Throwable error) {
            Log.w("WhatsNew", "unavailable " + error);
        }
    }

    private int c(int color) { return ThemeStore.map(color); }
    private int dp(float n) { return Math.round(n * activity.getResources().getDisplayMetrics().density); }

    private TextView text(String value, float size, Typeface face, int color) {
        TextView view = new TextView(activity);
        Lang.setText(view, value);
        view.setTextSize(size);
        view.setTypeface(face);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        view.setLineSpacing(dp(3), 1f);
        return view;
    }

    private GradientDrawable shape(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(activity);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private LinearLayout.LayoutParams margins(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    private TextView pill(String label, int fill, int ink, Runnable click) {
        TextView view = text(label, 16, bold, ink);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(dp(52));
        view.setPadding(dp(20), 0, dp(20), 0);
        view.setFocusable(true);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff), shape(fill, 26), null));
        view.setOnClickListener(v -> click.run());
        return view;
    }

    private void bullet(LinearLayout parent, String line, int dot, int ink, int top) {
        LinearLayout row = new LinearLayout(activity);
        TextView mark = text("•", 15, bold, dot);
        row.addView(mark, margins(dp(7), -2, 0, 0, 8, 0));
        row.addView(text(line, 14.5f, regular, ink), new LinearLayout.LayoutParams(0, -2, 1));
        parent.addView(row, margins(-1, -2, 0, top, 0, 0));
    }

    private void open() {
        dialog = new Dialog(activity, android.R.style.Theme_Material_NoActionBar);
        FrameLayout frame = new FrameLayout(activity);
        frame.setBackgroundColor(c(ThemeStore.map(BG)));
        // On tablets and unfolded phones the page keeps a readable width, centred in the window.
        LinearLayout root = new LinearLayout(activity) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int most = dp(720);
                if (MeasureSpec.getSize(widthSpec) > most) widthSpec = MeasureSpec.makeMeasureSpec(most, MeasureSpec.EXACTLY);
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        root.setOrientation(LinearLayout.VERTICAL);
        frame.addView(root, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER_HORIZONTAL));

        ScrollView scroll = new ScrollView(activity);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout body = column();
        body.setPadding(dp(20), dp(28), dp(20), dp(24));
        scroll.addView(body, new FrameLayout.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        TextView tag = text("Spotishit " + VERSION, 12.5f, bold, c(ThemeStore.map(HIGH)));
        tag.setPadding(dp(12), dp(6), dp(12), dp(6));
        tag.setBackground(shape((c(ThemeStore.map(HIGH)) & 0x00ffffff) | 0x26000000, 14));
        LinearLayout.LayoutParams tagSize = new LinearLayout.LayoutParams(-2, -2);
        body.addView(tag, tagSize);
        body.addView(text("What's new 🎉", 32, heavy, c(ThemeStore.map(TEXT))), margins(-1, -2, 0, 16, 0, 0));
        body.addView(text("Our biggest update since v" + SINCE + ": real lossless audio, a new extension store, and hundreds of improvements. Here are the highlights.", 15, regular, c(ThemeStore.map(TEXT2))), margins(-1, -2, 0, 10, 0, 8));

        body.addView(lossless(), margins(-1, -2, 0, 18, 0, 0));
        body.addView(downloads(), margins(-1, -2, 0, 12, 0, 0));
        body.addView(store(), margins(-1, -2, 0, 12, 0, 0));
        for (String[] section : SECTIONS) body.addView(card(section), margins(-1, -2, 0, 12, 0, 0));
        body.addView(auto(), margins(-1, -2, 0, 12, 0, 0));
        body.addView(text("Thanks for using Spotishit 💜", 14, regular, c(ThemeStore.map(TEXT2))), margins(-2, -2, 0, 24, 0, 4));
        ((LinearLayout.LayoutParams) body.getChildAt(body.getChildCount() - 1).getLayoutParams()).gravity = Gravity.CENTER_HORIZONTAL;

        LinearLayout bar = column();
        bar.setPadding(dp(20), dp(12), dp(20), dp(16));
        bar.setBackgroundColor(c(ThemeStore.map(BG)));
        bar.setElevation(dp(8));
        boolean christmas = christmasSeason();
        bar.addView(pill(christmas ? "Next 🎄" : "Let's go 🚀", c(ThemeStore.map(HIGH)), 0xffffffff, () -> {
            dialog.dismiss();
            if (christmas) christmas();
        }), new LinearLayout.LayoutParams(-1, -2));
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));

        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(frame, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        dialog.setContentView(frame);
        dialog.show();
        dialog.getWindow().setLayout(-1, -1);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(dialog.getWindow(), false);
        dialog.getWindow().setStatusBarColor(c(ThemeStore.map(BG)));
        dialog.getWindow().setNavigationBarColor(c(ThemeStore.map(BG)));
        dialog.getWindow().setWindowAnimations(android.R.style.Animation_Dialog);
        frame.requestApplyInsets();
        for (int i = 0; i < body.getChildCount(); i++) {
            View child = body.getChildAt(i);
            child.setAlpha(0f);
            child.setTranslationY(dp(18));
            child.animate().alpha(1f).translationY(0f).setStartDelay(60L * Math.min(i, 8)).setDuration(320).start();
        }
    }

    private LinearLayout hero(int[] glow, String badge, String hype, String title, String pitch) {
        LinearLayout card = column();
        card.setPadding(dp(20), dp(20), dp(20), dp(20));
        GradientDrawable fill = new GradientDrawable(GradientDrawable.Orientation.TL_BR, glow);
        fill.setCornerRadius(dp(24));
        card.setBackground(fill);
        LinearLayout head = new LinearLayout(activity);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView tag = text(badge, 11.5f, bold, 0xff2a1530);
        tag.setPadding(dp(10), dp(5), dp(10), dp(5));
        tag.setBackground(shape(0xffffd2e6, 12));
        head.addView(tag, new LinearLayout.LayoutParams(-2, -2));
        head.addView(text(hype, 12.5f, bold, 0xccffffff), margins(-2, -2, 10, 0, 0, 0));
        card.addView(head);
        card.addView(text(title, 24, heavy, 0xffffffff), margins(-1, -2, 0, 14, 0, 0));
        card.addView(text(pitch, 15, regular, 0xe6ffffff), margins(-1, -2, 0, 8, 0, 4));
        return card;
    }

    private View lossless() {
        LinearLayout card = hero(new int[] {0xff3a2a08, 0xff5a3a10, 0xff2a1a40}, "💎 LOSSLESS", "The headline feature",
                "Lossless audio, for real", "Hear every song the way it was mastered. Spotishit now plays true lossless FLAC and ALAC, and proves it.");
        for (String perk : LOSSLESS_PERKS) bullet(card, perk, 0xffffe08a, 0xf0ffffff, 10);
        TextView how = text("Turn it on: pick Lossless as your quality in Settings", 13.5f, bold, 0xffffffff);
        how.setPadding(dp(14), dp(12), dp(14), dp(12));
        how.setBackground(shape(0x33ffffff, 16));
        card.addView(how, margins(-1, -2, 0, 16, 0, 0));
        return card;
    }

    private View downloads() {
        LinearLayout card = hero(new int[] {0xff10302a, 0xff154038, 0xff1d3a5a}, "⬇️ DOWNLOADS", "Lossless, offline",
                "Lossless downloads", "Save your music as real lossless files and keep whole playlists on your phone.");
        for (String perk : DOWNLOAD_PERKS) bullet(card, perk, 0xffa8f0d8, 0xf0ffffff, 10);
        return card;
    }

    private View store() {
        LinearLayout card = hero(new int[] {0xff3a1450, 0xff5a1a5e, 0xff7a2a48}, "🧩 EXTENSIONS", "More sources than ever",
                "A new extension store", "Find, install and order your sources in one place.");
        for (String perk : STORE_PERKS) bullet(card, perk, 0xffffd2e6, 0xf0ffffff, 10);
        TextView how = text("Open it: Settings → Extensions", 13.5f, bold, 0xffffffff);
        how.setPadding(dp(14), dp(12), dp(14), dp(12));
        how.setBackground(shape(0x33ffffff, 16));
        card.addView(how, margins(-1, -2, 0, 16, 0, 0));
        return card;
    }

    /** True from 1 to 30 December, when the Christmas look is shown (see Vibes.holiday). */
    static boolean christmasSeason() {
        try {
            return "Christmas".equals(com.music.spotui.vibes.Vibes.INSTANCE.holidayName());
        } catch (Throwable error) {
            return false;
        }
    }

    /**
     * The second page, shown after the release notes in December: it introduces the Christmas look
     * (fairy lights along the top and snow on the player bar) and opens the Customize editor.
     */
    private void christmas() {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        Dialog page = new Dialog(activity, android.R.style.Theme_Material_NoActionBar);
        FrameLayout frame = new FrameLayout(activity);
        GradientDrawable night = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {0xff0b1d2e, 0xff123a2a, 0xff3a0f16});
        frame.setBackground(night);
        LinearLayout body = column();
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        body.setPadding(dp(28), dp(28), dp(28), dp(24));
        frame.addView(body, new FrameLayout.LayoutParams(Math.min(dp(560), activity.getResources().getDisplayMetrics().widthPixels), -1, Gravity.CENTER_HORIZONTAL));

        LinearLayout middle = column();
        middle.setGravity(Gravity.CENTER_HORIZONTAL);
        body.addView(middle, new LinearLayout.LayoutParams(-1, 0, 1));
        middle.addView(new View(activity), new LinearLayout.LayoutParams(-1, 0, 1));
        TextView tree = text("🎄", 72, regular, 0xffffffff);
        tree.setGravity(Gravity.CENTER);
        middle.addView(tree, new LinearLayout.LayoutParams(-2, -2));
        TextView title = text("Merry Christmas!", 34, heavy, 0xffffffff);
        title.setGravity(Gravity.CENTER);
        middle.addView(title, margins(-1, -2, 0, 18, 0, 0));
        TextView line = text("Our new Christmas look is here ❄️", 18, bold, 0xffffe08a);
        line.setGravity(Gravity.CENTER);
        middle.addView(line, margins(-1, -2, 0, 10, 0, 0));
        TextView pitch = text("Fairy lights hang along the top of the app and snow settles on the player bar, all through December. "
                + "Want falling snow, baubles or icicles, or your own colours? You can change your theme any time in the appearance editor.", 15, regular, 0xe6ffffff);
        pitch.setGravity(Gravity.CENTER);
        middle.addView(pitch, margins(-1, -2, 0, 14, 0, 0));
        middle.addView(new View(activity), new LinearLayout.LayoutParams(-1, 0, 1));

        body.addView(pill("✨  Open the appearance editor", 0xffffffff, 0xff123a2a, () -> {
            page.dismiss();
            try {
                com.music.spotui.vibes.VibeStudioActivity.open(activity, "decorations");
            } catch (Throwable error) {
                Log.w("WhatsNew", "editor unavailable " + error);
            }
        }), new LinearLayout.LayoutParams(-1, -2));
        TextView later = text("Maybe later", 15, bold, 0xccffffff);
        later.setGravity(Gravity.CENTER);
        later.setMinHeight(dp(48));
        later.setFocusable(true);
        later.setOnClickListener(v -> page.dismiss());
        body.addView(later, margins(-1, -2, 0, 6, 0, 0));

        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(frame, (v, insets) -> {
            androidx.core.graphics.Insets bars = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return insets;
        });
        page.setContentView(frame);
        page.show();
        page.getWindow().setLayout(-1, -1);
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(page.getWindow(), false);
        page.getWindow().setStatusBarColor(0xff0b1d2e);
        page.getWindow().setNavigationBarColor(0xff3a0f16);
        page.getWindow().setWindowAnimations(android.R.style.Animation_Dialog);
        frame.requestApplyInsets();
        for (int i = 0; i < middle.getChildCount(); i++) {
            View child = middle.getChildAt(i);
            child.setAlpha(0f);
            child.setTranslationY(dp(18));
            child.animate().alpha(1f).translationY(0f).setStartDelay(90L * i).setDuration(380).start();
        }
    }

    private LinearLayout titled(String emoji, String title) {
        LinearLayout card = column();
        card.setPadding(dp(18), dp(18), dp(18), dp(18));
        card.setBackground(shape(c(ThemeStore.map(SURFACE)), 22));
        LinearLayout head = new LinearLayout(activity);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView icon = text(emoji, 20, regular, c(ThemeStore.map(TEXT)));
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(shape(c(ThemeStore.map(RAISED)), 14));
        head.addView(icon, new LinearLayout.LayoutParams(dp(42), dp(42)));
        head.addView(text(title, 17, bold, c(ThemeStore.map(TEXT))), margins(0, -2, 14, 0, 0, 0));
        ((LinearLayout.LayoutParams) head.getChildAt(1).getLayoutParams()).weight = 1;
        card.addView(head);
        return card;
    }

    private View card(String[] section) {
        LinearLayout card = titled(section[0], section[1]);
        for (int i = 2; i < section.length; i++) bullet(card, section[i], c(ThemeStore.map(HIGH)), c(ThemeStore.map(TEXT2)), i == 2 ? 14 : 8);
        return card;
    }

    private View auto() {
        LinearLayout card = titled("🚗", "Android Auto");
        card.addView(text("Rebuilt for the car: Home, Library, Podcasts and Search as big grids, synced lyrics and the queue on the car screen, voice requests, and Repeat and Song radio buttons.", 14.5f, regular, c(ThemeStore.map(TEXT2))), margins(-1, -2, 0, 14, 0, 4));
        card.addView(text("Android Auto hides apps that aren't from the Play Store, so turn this on once:", 13.5f, regular, c(ThemeStore.map(TEXT2))), margins(-1, -2, 0, 8, 0, 2));
        for (int i = 0; i < AUTO_STEPS.length; i++) {
            LinearLayout row = new LinearLayout(activity);
            TextView number = text(String.valueOf(i + 1), 12.5f, bold, 0xffffffff);
            number.setGravity(Gravity.CENTER);
            number.setBackground(shape(c(ThemeStore.map(HIGH)), 11));
            row.addView(number, new LinearLayout.LayoutParams(dp(22), dp(22)));
            row.addView(text(AUTO_STEPS[i], 14, regular, c(ThemeStore.map(TEXT))), margins(0, -2, 12, 2, 0, 0));
            ((LinearLayout.LayoutParams) row.getChildAt(1).getLayoutParams()).weight = 1;
            card.addView(row, margins(-1, -2, 0, 10, 0, 0));
        }
        return card;
    }
}
