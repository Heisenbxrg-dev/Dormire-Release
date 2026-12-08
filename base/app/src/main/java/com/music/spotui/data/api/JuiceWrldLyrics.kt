package com.music.spotui.data.api

import com.music.spotui.data.entity.LyricLine
import com.music.spotui.data.entity.Lyrics
import org.json.JSONArray
import org.json.JSONObject

/**
 * juicewrldapi (https://juicewrldapi.com/juicewrld): the archive of Juice WRLD's songs, unreleased
 * ones included, with their lyrics. `GET /songs/?search=<title>` answers
 * `{"count", "results": [{"name", "length" ("3:06"), "credited_artists", "has_lyrics", "lyrics"
 * (plain), "synced_lyrics" (an LRC), ...}]}`: one request gives the lyrics, timed by line.
 * The request is made by [LyricsApi] (its health and time limits); this only picks and reads.
 */
internal object JuiceWrldLyrics {
    const val BASE = "https://juicewrldapi.com/juicewrld"

    /** The name shown with the lyrics, and what [LyricsApi.sourceOf] recognises. */
    const val PROVIDER = "juicewrldapi"

    /** A version of the song this much longer or shorter than the file is another recording. */
    const val MAX_GAP_MS = 15_000L

    /** One of the song's artists is Juice WRLD (however the tag spells it). */
    fun isJuiceWrld(artist: String): Boolean = LyricsMatch.key(artist).let { "juicewrld" in it || "juiceworld" in it }

    /**
     * His files on the phone are asked here first: a song without a Spotify id (a file of the
     * device) by him is, nearly always, one that was never released.
     */
    fun isDefaultFor(trackId: String, artist: String): Boolean = trackId.isBlank() && isJuiceWrld(artist)

    private val asides = Regex("""\s*[(\[][^)\]]*[)\]]""")
    private val spaces = Regex("""\s+""")
    private val clock = Regex("""(\d+):(\d{2})(?::(\d{2}))?""")

    /** The title to search: "Juice WRLD - Bandit (Unreleased) [Prod. X]" is "Bandit". */
    fun searchTitle(raw: String): String {
        var t = raw.trim()
        val dash = t.indexOf(" - ")
        if (dash > 0 && isJuiceWrld(t.substring(0, dash))) t = t.substring(dash + 3)
        return t.replace(asides, " ").substringBefore(" - ").replace(spaces, " ").trim()
    }

    /** "3:06" (or "1:03:06") in ms, 0 when [s] is not a length. */
    fun lengthMs(s: String): Long {
        val m = clock.find(s) ?: return 0L
        val a = m.groupValues[1].toLong(); val b = m.groupValues[2].toLong(); val c = m.groupValues[3].takeIf { it.isNotEmpty() }?.toLong()
        return (if (c == null) a * 60 + b else a * 3600 + b * 60 + c) * 1000
    }

    /**
     * The song of [items] (the `results` of /songs/) that is [title] and has lyrics, or null: the
     * same title (asides left out) first, one that only begins with it or is begun by it after,
     * and of the same length (within [MAX_GAP_MS] when both are known), the closest. One with
     * timed lyrics comes before one with plain text only.
     */
    fun pick(items: JSONArray, title: String, durationMs: Long): JSONObject? {
        val want = LyricsMatch.key(searchTitle(title))
        if (want.isEmpty()) return null
        var best: JSONObject? = null
        var bestScore = Long.MAX_VALUE
        for (i in 0 until items.length()) {
            val o = items.optJSONObject(i) ?: continue
            val timed = o.optString("synced_lyrics").isNotBlank()
            if (!timed && o.optString("lyrics").isBlank()) continue
            val names = listOf(o.optString("name")) + (o.optJSONArray("track_titles")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty())
            val keys = names.map { LyricsMatch.key(searchTitle(it)) }.filter { it.isNotEmpty() }
            val exact = keys.any { it == want }
            if (!exact && keys.none { it.startsWith(want) || want.startsWith(it) }) continue
            val candMs = lengthMs(o.optString("length"))
            val gap = if (durationMs > 0 && candMs > 0) kotlin.math.abs(candMs - durationMs) else 0L
            if (gap > MAX_GAP_MS) continue
            val score = gap + (if (exact) 0L else 1_000_000L) + (if (timed) 0L else 10_000_000L)
            if (score < bestScore) { bestScore = score; best = o }
        }
        return best
    }

    /** The lyrics of [song] (an item of `results`): its LRC, or its plain text when it has no timing; null when it has neither. */
    fun parse(song: JSONObject): Lyrics? {
        val lrc = song.optString("synced_lyrics").takeIf { it.isNotBlank() }
        if (lrc != null) {
            val lines = LyricsApi.parseLrc(lrc)
            if (lines.isNotEmpty()) return Lyrics(lines, synced = true, provider = PROVIDER)
        }
        val plain = song.optString("lyrics").takeIf { it.isNotBlank() } ?: return null
        return Lyrics(plain.split("\n").map { LyricLine(0L, it.trim()) }, synced = false, provider = PROVIDER)
    }
}
