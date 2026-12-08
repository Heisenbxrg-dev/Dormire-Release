package com.music.spotui.data.api

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** juicewrldapi: which songs are his, which hit is the file's song, and how its lyrics are read. */
class JuiceWrldLyricsTest {
    // /songs/?search=bottle, cut down: the released-less "unreleased" song with its LRC, and its Pro Tools session without lyrics.
    private val answer = JSONObject(
        """{"count":2,"next":null,"previous":null,"results":[
        {"id":94444,"name":"Bottle","category":"unreleased","track_titles":["Bottle"],"credited_artists":"Juice WRLD","length":"3:06",
         "lyrics":"Ooh, drownin' in a Hennessy bottle\nYeah (Ooh-ooh)","has_lyrics":true,
         "synced_lyrics":"[00:00.76] Ooh, drownin' in a Hennessy bottle\n[00:08.16] Yeah (Ooh-ooh)\n[00:10.98] Drownin' in a Hennessy bottle (Bottle)"},
        {"id":96088,"name":"Bottle","category":"recording_session","track_titles":["Bottle"],"credited_artists":"Juice WRLD","length":"",
         "lyrics":"","synced_lyrics":"","has_lyrics":false}]}""",
    ).getJSONArray("results")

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

    @Test fun aLengthIsRead() {
        assertEquals(186_000L, JuiceWrldLyrics.lengthMs("3:06"))
        assertEquals(3_966_000L, JuiceWrldLyrics.lengthMs("1:06:06"))
        assertEquals(0L, JuiceWrldLyrics.lengthMs(""))
    }

    @Test fun theSongWithLyricsIsPickedForItsTitleAndLength() {
        assertEquals(94444, JuiceWrldLyrics.pick(answer, "Bottle (Unreleased)", 185_000)!!.getInt("id"))
        // No length known for the file: the title is enough.
        assertEquals(94444, JuiceWrldLyrics.pick(answer, "Juice WRLD - Bottle", 0)!!.getInt("id"))
        // Another recording, another song, or none with lyrics.
        assertNull(JuiceWrldLyrics.pick(answer, "Bottle", 120_000))
        assertNull(JuiceWrldLyrics.pick(answer, "Bandit", 186_000))
    }

    @Test fun theLrcIsReadLineByLine() {
        val l = JuiceWrldLyrics.parse(JuiceWrldLyrics.pick(answer, "Bottle", 186_000)!!)
        assertNotNull(l)
        assertTrue(l!!.synced)
        assertEquals("juicewrldapi", l.provider)
        assertEquals(listOf(760L, 8160L, 10980L), l.lines.map { it.timeMs })
        assertEquals("Yeah (Ooh-ooh)", l.lines[1].text)
    }

    @Test fun plainLyricsAreKeptWhenThereIsNoTiming() {
        val l = JuiceWrldLyrics.parse(JSONObject("""{"lyrics":"one\ntwo","synced_lyrics":""}"""))
        assertNotNull(l)
        assertFalse(l!!.synced)
        assertEquals(listOf("one", "two"), l.lines.map { it.text })
    }

    @Test fun nothingToShowIsNull() {
        assertNull(JuiceWrldLyrics.parse(JSONObject("""{"lyrics":"","synced_lyrics":""}""")))
    }
}
