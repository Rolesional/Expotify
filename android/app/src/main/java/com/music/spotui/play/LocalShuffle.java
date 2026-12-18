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

package com.music.spotui.play;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Framework component for local shuffle. */
public final class LocalShuffle {
    private static final String TAG = "LocalShuffle";
    private static final int OFF = 0;
    private static final int SHUFFLE = 1;
    private static final int SMART = 2;
    private static final Object LOCK = new Object();
    private static final Random RANDOM = new Random();
    private static volatile int mode = -1;
    private static List<Object> original;
    private static List<Object> ours;
    private static Object savedContext;

    private LocalShuffle() {
    }

    private static int current() {
        int value = mode;
        if (value >= 0) {
            return value;
        }
        synchronized (LOCK) {
            if (mode < 0) {
                int saved = OFF;
                Context context = Refl.app();
                if (context != null) {
                    saved = context.getSharedPreferences("nbplay", 0).getInt("shuffle", OFF);
                }
                mode = saved;
            }
            return mode;
        }
    }

    private static void save(int value) {
        Context context = Refl.app();
        if (context != null) {
            SharedPreferences.Editor editor = context.getSharedPreferences("nbplay", 0).edit();
            editor.putInt("shuffle", value);
            editor.apply();
        }
    }

    public static String wire() {
        int value = current();
        return value == SMART ? "smart_shuffle" : value == SHUFFLE ? "shuffle" : "off";
    }

    public static boolean enabled() {
        return current() != OFF;
    }

    static boolean smart() {
        return current() == SMART;
    }

    static Object state() {
        return Refl.staticField("com.music.spotui.di.SongPlayer", "boundState");
    }

    @SuppressWarnings("unchecked")
    static List<Object> queue(Object state) {
        Object value = Refl.stateValue(Refl.call(state, "getQueue"));
        return value instanceof List ? (List<Object>) value : null;
    }

    static int songId(Object state) {
        Object value = Refl.stateValue(Refl.call(state, "getSongId"));
        return value instanceof Number ? ((Number) value).intValue() : -1;
    }

    static int indexOf(List<Object> list, int songId) {
        for (int i = 0; i < list.size(); i++) {
            Song song = Song.of(list.get(i));
            if (song != null && song.id == songId) {
                return i;
            }
        }
        return -1;
    }

    static void setQueue(Object state, List<Object> list) {
        Refl.call(state, "updateQueue", list, queueContext(state));
    }

    /**
     * The Spotify context to keep with a queue this tracker sets: none while shuffle is on (the
     * shuffled order is not the context's), and the context saved when shuffle was switched on
     * once it is off again.
     */
    private static Object queueContext(Object state) {
        Object context = Refl.stateValue(Refl.call(state, "getSpotifyPlaybackContext"));
        synchronized (LOCK) {
            if (context != null) {
                savedContext = context;
            }
            if (current() == OFF) {
                if (context == null) {
                    context = savedContext;
                }
                savedContext = null;
            } else {
                context = null;
            }
        }
        return context;
    }

    /**
     * Sets [list] (or keeps the queue when it is null), the selected [index] (when it is 0 or
     * more) and the shuffle flag together, so the session is saved once with all three and a
     * restart never sees a reordered queue with the old flag.
     */
    @SuppressWarnings("unchecked")
    static void publish(Object state, List<Object> list, int index, boolean flag) {
        if (state instanceof com.music.spotui.di.CurrentSongState) {
            Object context = list == null ? null : queueContext(state);
            ((com.music.spotui.di.CurrentSongState) state).applyQueueState(
                    (List) list,
                    (com.music.spotui.di.SpotifyPlaybackContext) context,
                    index,
                    Boolean.valueOf(flag));
            return;
        }
        if (list != null) {
            setQueue(state, list);
        }
        setIndex(state, index);
        setFlag(state, flag);
    }

    static void setIndex(Object state, int index) {
        if (index >= 0) {
            Refl.setState(Refl.call(state, "getSongIndex"), Integer.valueOf(index));
        }
    }

    static void setFlag(Object state, boolean value) {
        Refl.setState(Refl.call(state, "getShuffle"), Boolean.valueOf(value));
        // The queue change that came with the flag was saved before the flag was set; saving
        // again stores both together, so a restart does not see a shuffled queue with shuffle off.
        if (state instanceof com.music.spotui.di.CurrentSongState) {
            ((com.music.spotui.di.CurrentSongState) state).persistSessionState();
        }
    }

    /**
     * The position of the song [songId] in [list]: the selected index when it is valid and holds
     * that song (a queue can hold the same song more than once), otherwise its first position.
     */
    static int indexFor(Object state, List<Object> list, int songId) {
        Object value = Refl.stateValue(Refl.call(state, "getSongIndex"));
        if (value instanceof Number) {
            int at = ((Number) value).intValue();
            if (at >= 0 && at < list.size()) {
                Song song = Song.of(list.get(at));
                if (song != null && song.id == songId) {
                    return at;
                }
            }
        }
        return indexOf(list, songId);
    }

    static boolean owns(Object state) {
        List<Object> now = queue(state);
        return ours != null && now == ours;
    }

    static void adopt(List<Object> list) {
        synchronized (LOCK) {
            ours = list;
        }
    }

    /**
     * Takes a queue restored from the saved session as the shuffled order this tracker owns, so
     * the first song notification after a cold start keeps the saved order instead of shuffling
     * it again. The order before shuffling is not saved, so turning shuffle off afterwards keeps
     * the current order.
     */
    @SuppressWarnings("unchecked")
    public static void adoptRestored(List<?> queue) {
        if (queue == null || queue.isEmpty() || current() == OFF) {
            return;
        }
        synchronized (LOCK) {
            ours = (List<Object>) queue;
            original = null;
        }
    }

    /**
     * Keeps ownership of the shuffled order when the queue list is replaced by a copy with the
     * same songs in the same order (a cover or a length filled in), so the next song does not
     * shuffle the queue again.
     */
    @SuppressWarnings("unchecked")
    public static void replacedList(List<?> before, List<?> after) {
        if (before == null || after == null || before == after) {
            return;
        }
        synchronized (LOCK) {
            if (ours != null && ours == before) {
                ours = (List<Object>) after;
            }
        }
    }

    static List<Object> mixed(List<Object> source, int firstId) {
        List<Object> rest = new ArrayList<Object>();
        Object first = null;
        for (Object item : source) {
            Song song = Song.of(item);
            if (first == null && song != null && song.id == firstId) {
                first = item;
            } else {
                rest.add(item);
            }
        }
        Collections.shuffle(rest, RANDOM);
        spread(rest);
        List<Object> out = new ArrayList<Object>(source.size());
        if (first != null) {
            out.add(first);
        }
        out.addAll(rest);
        return out;
    }

    private static void spread(List<Object> list) {
        for (int i = 1; i < list.size(); i++) {
            Song a = Song.of(list.get(i - 1));
            Song b = Song.of(list.get(i));
            if (a == null || b == null || a.artist.length() == 0 || !a.lead().equals(b.lead())) {
                continue;
            }
            for (int j = i + 1; j < list.size(); j++) {
                Song c = Song.of(list.get(j));
                Song after = i + 1 < list.size() && j != i + 1 ? Song.of(list.get(i + 1)) : null;
                if (c != null && !c.lead().equals(a.lead()) && (after == null || !after.lead().equals(c.lead()))) {
                    Collections.swap(list, i, j);
                    break;
                }
            }
        }
    }

    public static boolean set(String wire) {
        int next;
        if ("off".equals(wire)) {
            next = OFF;
        } else if ("shuffle".equals(wire)) {
            next = SHUFFLE;
        } else if ("smart_shuffle".equals(wire)) {
            next = SMART;
        } else {
            return false;
        }
        synchronized (LOCK) {
            mode = next;
        }
        save(next);
        try {
            Object state = state();
            if (state != null) {
                apply(state);
            }
        } catch (Throwable error) {
            Log.w(TAG, "apply failed: " + error);
        }
        Log.i(TAG, "mode=" + wire());
        ShuffleModeState.publish(wire());
        // While a paired TV is the output, the TV plays the queue, so it gets the same mode.
        com.music.spotui.tvsync.TvCast.forwardShuffleMode(wire());
        LikeBus.refreshNotification();
        return true;
    }

    /**
     * Takes the mode reported by a paired TV that is the output. The TV has already reordered
     * its queue, and the phone shows that queue, so the phone's queue is not reordered here and
     * nothing is sent back to the TV.
     */
    public static void adoptRemote(String wire) {
        int next;
        if ("off".equals(wire)) {
            next = OFF;
        } else if ("shuffle".equals(wire)) {
            next = SHUFFLE;
        } else if ("smart_shuffle".equals(wire)) {
            next = SMART;
        } else {
            return;
        }
        if (next == current()) {
            return;
        }
        synchronized (LOCK) {
            mode = next;
        }
        save(next);
        try {
            Object state = state();
            if (state != null) {
                setFlag(state, next != OFF);
            }
        } catch (Throwable error) {
            Log.w(TAG, "flag failed: " + error);
        }
        ShuffleModeState.publish(wire());
        LikeBus.refreshNotification();
    }

    private static void apply(Object state) {
        List<Object> queue = queue(state);
        int id = songId(state);
        if (queue == null) {
            return;
        }
        if (current() == OFF) {
            List<Object> restored = restore(queue, id);
            if (restored != null) {
                publish(state, restored, indexOf(restored, id), false);
            } else {
                setFlag(state, false);
            }
            return;
        }
        if (!owns(state) && !queue.isEmpty()) {
            List<Object> shuffled = mixed(queue, id);
            synchronized (LOCK) {
                original = new ArrayList<Object>(queue);
                ours = shuffled;
            }
            publish(state, shuffled, indexOf(shuffled, id), true);
        } else {
            setFlag(state, true);
        }
        if (current() == SMART) {
            SmartPicker.kick(state);
        }
    }

    /** The order before shuffling with the song [id] kept in it, or null when there is none. */
    private static List<Object> restore(List<Object> queue, int id) {
        List<Object> base;
        synchronized (LOCK) {
            base = original;
            original = null;
            ours = null;
        }
        SmartPicker.reset();
        if (base == null || queue.isEmpty()) {
            return null;
        }
        List<Object> out = new ArrayList<Object>(base);
        if (indexOf(out, id) < 0) {
            for (Object item : queue) {
                Song song = Song.of(item);
                if (song != null && song.id == id) {
                    out.add(0, item);
                    break;
                }
            }
        }
        return out;
    }

    public static void onSong(Object state, int id) {
        try {
            List<Object> queue = queue(state);
            if (queue != null) {
                int at = indexOf(queue, id);
                if (at >= 0) {
                    PlayHistory.started(Song.of(queue.get(at)));
                }
            }
            if (com.music.spotui.stream.PlaybackQueue.active(state) || current() == OFF || queue == null || queue.isEmpty()) {
                return;
            }
            if (!owns(state)) {
                List<Object> keep;
                synchronized (LOCK) {
                    keep = ours;
                }
                List<Object> next;
                if (keep != null && grows(keep, queue)) {
                    next = new ArrayList<Object>(keep);
                    Set<Integer> have = new HashSet<Integer>();
                    for (Object item : keep) {
                        Song song = Song.of(item);
                        if (song != null) {
                            have.add(song.id);
                        }
                    }
                    for (Object item : queue) {
                        Song song = Song.of(item);
                        if (song != null && !have.contains(song.id)) {
                            next.add(item);
                        }
                    }
                } else {
                    next = mixed(queue, id);
                    synchronized (LOCK) {
                        original = new ArrayList<Object>(queue);
                    }
                }
                synchronized (LOCK) {
                    ours = next;
                }
                publish(state, next, indexFor(state, next, id), true);
            } else {
                publish(state, null, indexFor(state, queue, id), true);
            }
            if (current() == SMART) {
                SmartPicker.kick(state);
            }
        } catch (Throwable error) {
            Log.w(TAG, "onSong failed: " + error);
        }
    }

    private static boolean grows(List<Object> before, List<Object> after) {
        Set<Integer> ids = new HashSet<Integer>();
        for (Object item : after) {
            Song song = Song.of(item);
            if (song != null) {
                ids.add(song.id);
            }
        }
        for (Object item : before) {
            Song song = Song.of(item);
            if (song != null && !ids.contains(song.id)) {
                return false;
            }
        }
        return after.size() > before.size();
    }

    public static void noted(Object state, boolean shuffled, List<Object> source) {
        try {
            if (shuffled) {
                if (current() == OFF) {
                    synchronized (LOCK) {
                        mode = SHUFFLE;
                    }
                    save(SHUFFLE);
                }
                List<Object> now = queue(state);
                synchronized (LOCK) {
                    original = source == null ? null : new ArrayList<Object>(source);
                    ours = now;
                }
            } else if (current() != OFF) {
                synchronized (LOCK) {
                    mode = OFF;
                    original = null;
                    ours = null;
                }
                save(OFF);
                SmartPicker.reset();
            }
            LikeBus.refreshNotification();
        } catch (Throwable error) {
            Log.w(TAG, "noted failed: " + error);
        }
    }

    public static void legacy(Object state) {
        setFlag(state, current() != OFF);
    }

    public static void append(Object model) {
        com.music.spotui.stream.PlaybackQueue.enqueue(null, model);
    }
}
