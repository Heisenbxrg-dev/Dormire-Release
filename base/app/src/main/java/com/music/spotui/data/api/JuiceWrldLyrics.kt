package com.music.spotui.data.api

import com.music.spotui.data.entity.LyricLine
import com.music.spotui.data.entity.LyricWord
import com.music.spotui.data.entity.Lyrics
import org.json.JSONArray
import org.json.JSONObject

/**
 * juicewrld.io's public API (https://juicewrld.io/developers): the fan archive of Juice WRLD's
 * songs, unreleased ones included, with their lyrics timed by line and by word. No key; 120
 * requests a minute; credit juicewrld.io wherever the lyrics are shown ([PROVIDER] is the credit).
 *
 * `GET /songs?q=<title>&hasLyrics=true` finds the song, `GET /songs/{id}/lyrics?format=json` gives
 * `lines` (`text`, `startMs`, `endMs`, `words`), `synced`, `wordSynced` and `plain`. The requests
 * are made by [LyricsApi] (its health and time limits); this only picks and reads.
 */
internal object JuiceWrldLyrics {
    const val BASE = "https://juicewrld.io/api/v1"

    /** The credit shown with the lyrics, and what [LyricsApi.sourceOf] recognises. */
    const val PROVIDER = "juicewrld.io"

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

    /** The title to search: "Juice WRLD - Bandit (Unreleased) [Prod. X]" is "Bandit". */
    fun searchTitle(raw: String): String {
        var t = raw.trim()
        val dash = t.indexOf(" - ")
        if (dash > 0 && isJuiceWrld(t.substring(0, dash))) t = t.substring(dash + 3)
        return t.replace(asides, " ").substringBefore(" - ").replace(spaces, " ").trim()
    }

    /**
     * The id of the song of [items] (the `data` of /songs) that is [title]: the same title (asides
     * left out) first, one that only begins with it or is begun by it after, and of the same
     * length (within [MAX_GAP_MS] when both are known), the closest. Null when none is.
     */
    fun pickSong(items: JSONArray, title: String, durationMs: Long): String? {
        val want = LyricsMatch.key(searchTitle(title))
        if (want.isEmpty()) return null
        var best: String? = null
        var bestScore = Long.MAX_VALUE
        for (i in 0 until items.length()) {
            val o = items.optJSONObject(i) ?: continue
            if (o.has("hasLyrics") && !o.optBoolean("hasLyrics")) continue
            val id = o.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: continue
            val cand = LyricsMatch.key(searchTitle(o.optString("title")))
            if (cand.isEmpty()) continue
            val exact = cand == want
            if (!exact && !cand.startsWith(want) && !want.startsWith(cand)) continue
            val candMs = (o.optJSONObject("duration")?.optDouble("seconds", 0.0) ?: 0.0).times(1000).toLong()
            val gap = if (durationMs > 0 && candMs > 0) kotlin.math.abs(candMs - durationMs) else 0L
            if (gap > MAX_GAP_MS) continue
            val score = gap + if (exact) 0L else 1_000_000L
            if (score < bestScore) { bestScore = score; best = id }
        }
        return best
    }

    /** The lyrics of the /songs/{id}/lyrics answer [root] (the object itself or its `data`), or null when it has none. */
    fun parse(root: JSONObject): Lyrics? {
        val o = root.optJSONObject("data") ?: root
        val arr = o.optJSONArray("lines")
        val wordSynced = o.optBoolean("wordSynced")
        val lines = ArrayList<LyricLine>()
        if (arr != null) for (i in 0 until arr.length()) {
            val l = arr.optJSONObject(i) ?: continue
            val text = l.optString("text").trim()
            val start = if (l.has("startMs") && !l.isNull("startMs")) l.optLong("startMs") else -1L
            lines += LyricLine(start.coerceAtLeast(0L), text.ifEmpty { "♪" }, if (wordSynced) wordsOf(l, text) else null)
        }
        val timed = o.optBoolean("synced", true) && lines.any { it.timeMs > 0 }
        if (timed) {
            // The empty (instrumental) lines in a run are one ♪, as for an LRC.
            val sorted = lines.sortedBy { it.timeMs }
            val kept = sorted.filterIndexed { i, l -> !(l.text == "♪" && i > 0 && sorted[i - 1].text == "♪") }
            return Lyrics(kept, synced = true, provider = PROVIDER)
        }
        val plain = o.optString("plain").takeIf { it.isNotBlank() }?.split("\n")
            ?: lines.map { it.text }.takeIf { it.isNotEmpty() }
            ?: return null
        return Lyrics(plain.map { LyricLine(0L, it.trim()) }, synced = false, provider = PROVIDER)
    }

    /**
     * The words of a line with their times, or null when the line carries none (or one is not
     * timed). Whole words get the space between them when the line's own text has it; a line
     * given in syllables is joined as it comes.
     */
    private fun wordsOf(line: JSONObject, text: String): List<LyricWord>? {
        val arr = line.optJSONArray("words") ?: return null
        val raw = ArrayList<Triple<Long, Long, String>>()
        for (j in 0 until arr.length()) {
            val w = arr.optJSONObject(j) ?: return null
            val t = w.optString("text").ifEmpty { w.optString("word") }
            val s = if (w.has("startMs")) w.optLong("startMs") else w.optLong("start", -1L)
            val e = if (w.has("endMs")) w.optLong("endMs") else w.optLong("end", s)
            if (s < 0) return null
            raw += Triple(s, e.coerceAtLeast(s), t)
        }
        if (raw.isEmpty()) return null
        val whole = raw.joinToString(" ") { it.third.trim() }.replace(spaces, " ") == text.replace(spaces, " ")
        return raw.mapIndexed { i, (s, e, t) ->
            val spaced = whole && i < raw.lastIndex && !t.endsWith(" ")
            LyricWord(s, e, if (spaced) "$t " else t)
        }
    }
}
