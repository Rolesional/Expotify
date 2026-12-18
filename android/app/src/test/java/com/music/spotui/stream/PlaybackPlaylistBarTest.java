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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.app.Application;
import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;

/** Checks that the playlist sticky bar keeps no destroyed activity. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, application = Application.class)
public class PlaybackPlaylistBarTest {

    /** Stands in for the navigation controller, which the bar asks for its context. */
    public static final class FakeNav {
        private final Context context;
        FakeNav(Context context) { this.context = context; }
        public Context getContext() { return context; }
    }

    private static void showBar(Object list, Object nav) {
        PlaybackPlaylistBar.bar(list, false, null, "Playlist", null, null, 0, null, null, false, nav, null, null, null, null);
    }

    @Test
    public void barsOfADestroyedActivityAreForgottenWithItsPendingBar() {
        Activity activity = Robolectric.buildActivity(Activity.class).create().get();
        int before = PlaybackPlaylistBar.keptBars();
        Object list = new Object();
        showBar(list, new FakeNav(activity));
        assertEquals(before + 1, PlaybackPlaylistBar.keptBars());
        // The list was not composed, so the bar still waits on this thread.
        assertTrue(PlaybackPlaylistBar.hasPending());

        PlaybackPlaylistBar.forget(activity);
        assertEquals(before, PlaybackPlaylistBar.keptBars());
        assertFalse(PlaybackPlaylistBar.hasPending());
    }

    @Test
    public void destroyingTheActivityForgetsItsBars() throws Exception {
        // The destroy callback is registered once per process; each test has its own
        // application, so this test registers it again on its own.
        Field watched = PlaybackPlaylistBar.class.getDeclaredField("destroyWatched");
        watched.setAccessible(true);
        watched.setBoolean(null, false);
        ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).create();
        int before = PlaybackPlaylistBar.keptBars();
        showBar(new Object(), new FakeNav(controller.get()));
        assertEquals(before + 1, PlaybackPlaylistBar.keptBars());
        assertTrue(PlaybackPlaylistBar.hasPending());

        controller.destroy();
        assertEquals(before, PlaybackPlaylistBar.keptBars());
        assertFalse(PlaybackPlaylistBar.hasPending());
    }
}
