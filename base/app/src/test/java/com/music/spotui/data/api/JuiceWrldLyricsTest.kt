package com.music.spotui.data.api

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** juicewrld.io: which songs are his, which hit is the file's song, and how the timed lyrics are read. */
class JuiceWrldLyricsTest {
    @Test fun hisFilesWithoutASpotifyIdAreTheDefault() {
        assertTrue(JuiceWrldLyrics.isDefaultFor("", "Juice WRLD"))
        assertTrue(JuiceWrldLyrics.isDefaultFor("", "JuiceWRLD, Future"))
        assertFalse(JuiceWrldLyrics.isDefaultFor("4uLU6hMCjMI75M1A2tKUQC", "Juice WRLD"))
        assertFalse(JuiceWrldLyrics.isDefaultFor("", "Someone Else"))
    }

    @Test fun theSearchedTitleLosesItsNoise() {
        assertEquals("Bandit", JuiceWrldLyrics.searchTitle("Juice WRLD - Bandit (Unreleased) [Prod. X]"))
        assertEquals("Lucid Dreams", JuiceWrldLyrics.searchTitle("Lucid Dreams (feat. Someone)"))
    }

    private fun items(vararg o: String) = JSONArray(o.toList().map { JSONObject(it) })

    @Test fun theClosestLengthWinsAndAnotherSongDoesNot() {
        val list = items(
            """{"id":"1","title":"Bandit","hasLyrics":true,"duration":{"seconds":200}}""",
            """{"id":"2","title":"Bandit","hasLyrics":true,"duration":{"seconds":150}}""",
            """{"id":"3","title":"Other","hasLyrics":true,"duration":{"seconds":151}}""",
        )
        assertEquals("2", JuiceWrldLyrics.pickSong(list, "Bandit (Unreleased)", 152_000))
        assertNull(JuiceWrldLyrics.pickSong(list, "Bandit", 100_000))
        assertEquals("1", JuiceWrldLyrics.pickSong(list, "Bandit", 0))
    }

    @Test fun linesAreTimedAndWordsKeepTheirSpaces() {
        val o = JSONObject(
            """{"data":{"synced":true,"wordSynced":true,"lines":[
                {"index":0,"text":"Hello there","startMs":1000,"endMs":2000,"words":[
                    {"text":"Hello","startMs":1000,"endMs":1400},{"text":"there","startMs":1500,"endMs":2000}]},
                {"index":1,"text":"","startMs":3000,"endMs":3500},
                {"index":2,"text":"","startMs":4000,"endMs":4500}]}}""",
        )
        val l = JuiceWrldLyrics.parse(o)
        assertNotNull(l)
        assertTrue(l!!.synced)
        assertEquals("juicewrld.io", l.provider)
        assertEquals(listOf("Hello there", "♪"), l.lines.map { it.text })
        assertEquals("Hello there", l.lines[0].words!!.joinToString("") { it.text })
        assertEquals(1500L, l.lines[0].words!![1].startMs)
    }

    @Test fun untimedLyricsAreKeptAsPlainText() {
        val l = JuiceWrldLyrics.parse(JSONObject("""{"synced":false,"plain":"one\ntwo","lines":[]}"""))
        assertNotNull(l)
        assertFalse(l!!.synced)
        assertEquals(listOf("one", "two"), l.lines.map { it.text })
    }

    @Test fun nothingToShowIsNull() {
        assertNull(JuiceWrldLyrics.parse(JSONObject("""{"synced":true,"lines":[]}""")))
    }
}
