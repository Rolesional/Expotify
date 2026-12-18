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

package com.music.spotui.playlistedit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the rules behind the playlist editing pages. */
class PlaylistEditLogicTest {
    private fun song(id: String) = AddCandidate(id, "Title $id", "Artist", "", 200_000, false)

    @Test fun roleFollowsCapabilitiesThenOwnership() {
        assertEquals(PlaylistRole.OWNER, PlaylistEditLogic.role("x", "y", canEditItems = true, canEditMetadata = true))
        assertEquals(PlaylistRole.OWNER, PlaylistEditLogic.role("me", "me", canEditItems = false, canEditMetadata = false))
        assertEquals(PlaylistRole.CONTRIBUTOR, PlaylistEditLogic.role("anna", "me", canEditItems = true, canEditMetadata = false))
        assertEquals(PlaylistRole.NONE, PlaylistEditLogic.role("anna", "me", canEditItems = false, canEditMetadata = false))
        assertEquals(PlaylistRole.NONE, PlaylistEditLogic.role("", "", canEditItems = false, canEditMetadata = false))
        assertTrue(PlaylistRole.CONTRIBUTOR.canAdd)
        assertFalse(PlaylistRole.CONTRIBUTOR.canEdit)
        assertTrue(PlaylistRole.OWNER.canEdit)
        assertFalse(PlaylistRole.NONE.canAdd)
    }

    @Test fun centreSquareAndSampleSize() {
        assertEquals(Triple(100, 0, 300), PlaylistEditLogic.centreSquare(500, 300))
        assertEquals(Triple(0, 50, 200), PlaylistEditLogic.centreSquare(200, 300))
        assertEquals(Triple(0, 0, 640), PlaylistEditLogic.centreSquare(640, 640))
        assertEquals(1, PlaylistEditLogic.sampleSize(1000, 800))
        assertEquals(2, PlaylistEditLogic.sampleSize(4000, 1300))
        assertEquals(4, PlaylistEditLogic.sampleSize(4032, 3024))
        assertEquals(1, PlaylistEditLogic.sampleSize(300, 300))
    }

    @Test fun seedsSpreadOverTheWholePlaylist() {
        val ids = (0 until 100).map { "t$it" }
        assertEquals(listOf("t0", "t25", "t50", "t74", "t99"), PlaylistEditLogic.seeds(ids, 5))
        assertEquals(listOf("a", "b"), PlaylistEditLogic.seeds(listOf("a", "", "b", "a"), 5))
        assertEquals(emptyList<String>(), PlaylistEditLogic.seeds(emptyList(), 5))
        assertEquals(listOf("t0"), PlaylistEditLogic.seeds(ids, 1))
    }

    @Test fun laterRoundsPickOtherSeeds() {
        val ids = (0 until 100).map { "t$it" }
        val first = PlaylistEditLogic.seeds(ids, 5, round = 0)
        val second = PlaylistEditLogic.seeds(ids, 5, round = 1)
        assertEquals(5, second.size)
        assertEquals(5, second.toSet().size)
        assertNotEquals(first, second)
        assertEquals(second, PlaylistEditLogic.seeds(ids, 5, round = 1))
    }

    @Test fun suggestionsInterleaveAndSkipKnownSongs() {
        val merged = PlaylistEditLogic.mergeSuggestions(
            listOf(
                listOf(song("a"), song("b"), song("c")),
                listOf(song("x"), song("a"), song("y")),
            ),
            exclude = setOf("c"),
            limit = 10,
        )
        assertEquals(listOf("a", "x", "b", "y"), merged.map { it.id })
        val limited = PlaylistEditLogic.mergeSuggestions(listOf(listOf(song("a"), song("b"), song("c"))), emptySet(), limit = 2)
        assertEquals(listOf("a", "b"), limited.map { it.id })
        assertEquals("spotify:track:a", song("a").uri)
    }

    @Test fun addersOnlyForPlaylistsWithSeveralPeople() {
        val anna = AddedBy("Anna", "", "spotify:user:anna")
        val bo = AddedBy("Bo", "", "spotify:user:bo")
        val solo = PlaylistEditLogic.addersByTrack(listOf("spotify:track:a" to anna, "spotify:track:b" to anna))
        assertTrue(solo.isEmpty())
        val shared = PlaylistEditLogic.addersByTrack(
            listOf(
                "spotify:track:a" to anna,
                "spotify:episode:e" to bo,
                "spotify:track:b" to bo,
                "spotify:track:a" to bo,
            ),
        )
        assertEquals(mapOf("a" to anna, "b" to bo), shared)
    }

    @Test fun inviteTextNamesThePlaylist() {
        assertEquals("“Road trip”\nhttps://example.invalid/p", PlaylistEditLogic.inviteText(" Road trip ", "https://example.invalid/p"))
        assertEquals("https://example.invalid/p", PlaylistEditLogic.inviteText("", "https://example.invalid/p"))
    }

    @Test fun visibilityComesFromTheBasePermission() {
        assertEquals(PlaylistVisibility.PUBLIC, PlaylistEditLogic.visibility("VIEWER"))
        assertEquals(PlaylistVisibility.PRIVATE, PlaylistEditLogic.visibility("BLOCKED"))
        assertEquals(PlaylistVisibility.COLLABORATIVE, PlaylistEditLogic.visibility("CONTRIBUTOR"))
        assertEquals(null, PlaylistEditLogic.visibility(null))
        assertEquals(null, PlaylistEditLogic.visibility("UNKNOWN"))
    }

    @Test fun onlyTheOwnerIsOfferedMakePublicOrPrivate() {
        assertTrue(PlaylistEditLogic.offersVisibilityChange(PlaylistRole.OWNER, PlaylistVisibility.PUBLIC))
        assertTrue(PlaylistEditLogic.offersVisibilityChange(PlaylistRole.OWNER, PlaylistVisibility.PRIVATE))
        assertFalse(PlaylistEditLogic.offersVisibilityChange(PlaylistRole.OWNER, PlaylistVisibility.COLLABORATIVE))
        assertFalse(PlaylistEditLogic.offersVisibilityChange(PlaylistRole.OWNER, null))
        assertFalse(PlaylistEditLogic.offersVisibilityChange(PlaylistRole.CONTRIBUTOR, PlaylistVisibility.PUBLIC))
        assertFalse(PlaylistEditLogic.offersVisibilityChange(null, PlaylistVisibility.PRIVATE))
    }

    @Test fun aChangeCountsAsAppliedOnlyWhenTheAccountAgrees() {
        assertTrue(PlaylistEditLogic.visibilityApplied(wantPublic = true, readBack = "VIEWER"))
        assertFalse(PlaylistEditLogic.visibilityApplied(wantPublic = true, readBack = "BLOCKED"))
        assertTrue(PlaylistEditLogic.visibilityApplied(wantPublic = false, readBack = "BLOCKED"))
        assertFalse(PlaylistEditLogic.visibilityApplied(wantPublic = false, readBack = "VIEWER"))
        assertFalse(PlaylistEditLogic.visibilityApplied(wantPublic = true, readBack = "CONTRIBUTOR"))
        // No permission in the answer: the request itself succeeded, so it counts.
        assertTrue(PlaylistEditLogic.visibilityApplied(wantPublic = false, readBack = null))
    }
}
