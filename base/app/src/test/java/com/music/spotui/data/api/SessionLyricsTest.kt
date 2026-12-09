package com.music.spotui.data.api

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Session edits: the transcript's tags, the LRC the tap-to-sync writes, the LRCLIB pick by length, the proof of work. */
class SessionLyricsTest {
    @Test fun theTranscriptLosesItsStructuralTags() {
        val raw = "[Intro]\nYeah yeah\r\n[Verse 1: Juice WRLD] I was lost  in the dark\n\n[Unused Verse]\n[Take 2]\nOoh, ooh\n   \n(ad-lib) hey"
        assertEquals(listOf("Yeah yeah", "I was lost in the dark", "Ooh, ooh", "(ad-lib) hey"), SessionLyrics.cleanLines(raw))
    }

    @Test fun anLrcIsWrittenAndReadBack() {
        assertEquals("[00:00.00]", SessionLyrics.stamp(0))
        assertEquals("[01:02.34]", SessionLyrics.stamp(62_340))
        assertEquals("[15:02.99]", SessionLyrics.stamp(902_999))
        val lrc = SessionLyrics.buildLrc(listOf("a", "b", "c"), listOf(1000, 5500, 61230))
        assertEquals("[00:01.00] a\n[00:05.50] b\n[01:01.23] c", lrc)
        assertEquals(listOf(1000L, 5500L, 61230L), LyricsApi.parseLrc(lrc).map { it.timeMs })
    }

    @Test fun lrclibIsPickedByLengthWithinThreeSeconds() {
        val arr = JSONArray(
            """[
            {"trackName":"Bandit","artistName":"Juice WRLD","duration":182,"syncedLyrics":"[00:01.00] x","plainLyrics":"x"},
            {"trackName":"Bandit","artistName":"Juice WRLD","duration":735,"syncedLyrics":null,"plainLyrics":"plain only"},
            {"trackName":"Bandit","artistName":"Juice WRLD","duration":734,"syncedLyrics":"[00:01.00] s","plainLyrics":"s"},
            {"trackName":"Bandit","artistName":"Someone Else","duration":734,"syncedLyrics":"[00:01.00] no","plainLyrics":"no"}]""",
        )
        assertEquals("[00:01.00] s", SessionLyrics.pickByDuration(arr, 734)?.optString("syncedLyrics"))
        assertNotNull(SessionLyrics.pickByDuration(arr, 736))
        assertNull(SessionLyrics.pickByDuration(arr, 600))
    }

    @Test fun theStudioTranscriptIsPickedByTitle() {
        val items = JSONArray(
            """[{"name":"Bandit","length":"","lyrics":"","track_titles":["Bandit"]},
            {"name":"Bandit (Session)","length":"15:02","lyrics":"[Verse 1]\nHello\nWorld","track_titles":["Bandit"]},
            {"name":"Other","lyrics":"zzz"}]""",
        )
        val text = SessionLyrics.pickTranscript(items, "Juice WRLD - Bandit (Session Edit)", 902_000)
        assertEquals(listOf("Hello", "World"), SessionLyrics.cleanLines(text.orEmpty()))
        assertNull(SessionLyrics.pickTranscript(items, "Nothing", 0))
    }

    @Test fun theProofOfWorkIsSolved() {
        val target = "0000FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFF"
        val n = SessionLyrics.solveChallenge("abc", target)
        assertNotNull(n)
        val h = java.security.MessageDigest.getInstance("SHA-256").digest("abc$n".toByteArray())
        assertTrue(h[0].toInt() == 0 && h[1].toInt() == 0)
        assertTrue(SessionLyrics.atMost(byteArrayOf(0, 5), byteArrayOf(0, 5)))
        assertFalse(SessionLyrics.atMost(byteArrayOf(1, 0), byteArrayOf(0, -1)))
        assertEquals(listOf<Byte>(10, -1), SessionLyrics.hexToBytes("0aFF")!!.toList())
        assertNull(SessionLyrics.hexToBytes("abc"))
    }

    @Test fun aLongFileOrASessionNameIsLookedUpAsAnEdit() {
        assertTrue(SessionLyrics.looksLikeSession("Bandit", 400_000))
        assertTrue(SessionLyrics.looksLikeSession("Bandit (Session Edit)", 100_000))
        assertFalse(SessionLyrics.looksLikeSession("Bandit", 180_000))
    }

    @Test fun editsOfTheSameTitleHaveTheirOwnKey() {
        val a = LyricsApi.Track("", "Bandit", "Juice WRLD", "", 734_000)
        val b = LyricsApi.Track("", "Bandit", "Juice WRLD", "", 700_000)
        val short = LyricsApi.Track("", "Bandit", "Juice WRLD", "", 182_000)
        assertFalse(a.key == b.key)
        assertEquals("bandit|juice wrld", short.key)
    }

    @Test fun pastedLrcIsCleanedAndAdurationIsRead() {
        assertEquals(902_000L, SessionLyrics.parseDuration("15:02"))
        assertEquals(4_322_000L, SessionLyrics.parseDuration("1:12:02"))
        assertEquals(0L, SessionLyrics.parseDuration("abc"))
        val (lrc, plain) = SessionLyrics.normalize("[00:05.5] b\r\n[00:01.00][00:30.00] a\nno stamp")!!
        assertEquals("[00:01.00] a\n[00:05.50] b\n[00:30.00] a", lrc)
        assertEquals("a\nb\na", plain)
        assertNull(SessionLyrics.normalize("just text"))
    }
}
