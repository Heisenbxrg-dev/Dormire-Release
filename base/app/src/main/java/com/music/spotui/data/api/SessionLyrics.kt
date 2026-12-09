package com.music.spotui.data.api

import com.music.spotui.data.entity.Lyrics
import java.io.File
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lyrics of Juice WRLD's session edits: the long versions (6-15+ minutes, extra verses, a length
 * that changes with the edit) that a normal lyrics database does not have, or has only for one
 * exact length.
 *
 *  - lookup: LRCLIB by the exact length (±[MAX_GAP_SEC] s), then the full studio transcript of
 *    juicewrldapi cleaned of its structural tags (plain text, to be timed by hand);
 *  - "tap to sync": the user times the lines while the song plays ([buildLrc]); the LRC is kept on
 *    the phone, per title + artist + length ([save], [lyrics]) and, when the user agrees,
 *    published on LRCLIB ([publish]) so the next person with the same edit finds it.
 *
 * Everything here that does not touch storage or the network is pure, for the unit tests.
 */
object SessionLyrics {
    /** Shown with lyrics timed by hand. */
    const val PROVIDER = "Sync personale"

    /** Shown with the studio transcript of juicewrldapi (plain text). */
    const val TRANSCRIPT_PROVIDER = "juicewrldapi (sessione)"

    /** An LRCLIB entry is the same edit when its length is this close to the file's. */
    const val MAX_GAP_SEC = 3

    /** A file this long is looked up as a session edit as well (the title may not say "session"). */
    const val LONG_EDIT_MS = 270_000L

    const val LRCLIB_ARTIST = "Juice WRLD"

    private const val LRCLIB = "https://lrclib.net/api"
    private const val UA = "JuiceWRLDUnreleasedApp/1.0 (Dormire; https://github.com/caruno-git/Revera)"

    private val sessionWord = Regex("""(?i)\b(session|sessions|edit|extended|studio)\b""")

    /** Whether [title] / [durationMs] look like a session edit (so the session look-ups are worth asking). */
    fun looksLikeSession(title: String, durationMs: Long): Boolean =
        durationMs >= LONG_EDIT_MS || sessionWord.containsMatchIn(title)

    /** "15:02" (or "1:15:02", or plain seconds "902") in ms; 0 when [s] is not a length. */
    fun parseDuration(s: String): Long {
        val parts = s.trim().split(':')
        if (parts.isEmpty() || parts.size > 3 || parts.any { it.isEmpty() || !it.all(Char::isDigit) }) return 0L
        return parts.map { it.toLong() }.fold(0L) { acc, n -> acc * 60 + n } * 1000
    }

    /**
     * Text pasted by the user ("[01:23.45] line", one or several stamps a line) as a clean LRC and its plain
     * text; null when it holds no timed line.
     */
    fun normalize(text: String): Pair<String, String>? {
        val lines = LyricsApi.parseLrc(text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n'))
        if (lines.isEmpty()) return null
        return buildLrc(lines.map { it.text }, lines.map { it.timeMs }) to lines.joinToString("\n") { it.text }
    }

    // ── Transcript → clean lines ──

    private val structural = Regex("""\[[^\]]*]""")
    private val spaces = Regex("""\s+""")

    /**
     * [raw] (a studio transcript) as a clean list of lines: the structural tags ("[Verse 1]",
     * "[Unused Verse]", "[Take 2]", "[Intro]"…) removed, wherever they stand in a line, the spaces
     * tidied and the empty lines dropped.
     */
    fun cleanLines(raw: String): List<String> =
        raw.replace("\r\n", "\n").replace('\r', '\n').split('\n')
            .map { structural.replace(it, " ").replace(spaces, " ").trim() }
            .filter { it.isNotEmpty() }

    // ── LRC ──

    /** "[mm:ss.xx]" for [ms] (minutes may pass 99: a session is long). */
    fun stamp(ms: Long): String {
        val c = ms.coerceAtLeast(0L) / 10
        return String.format(Locale.ROOT, "[%02d:%02d.%02d]", c / 6000, (c / 100) % 60, c % 100)
    }

    /** The LRC of [lines] started at [times] (ms), as many lines as there are times; line breaks of a line are folded. */
    fun buildLrc(lines: List<String>, times: List<Long>): String =
        lines.zip(times).joinToString("\n") { (text, t) -> stamp(t) + " " + text.replace('\n', ' ').trim() }

    // ── LRCLIB answers ──

    /**
     * Of the `/api/search` answers [arr] the one that is Juice WRLD's edit of [durationSec] (its
     * length within [MAX_GAP_SEC]), the one with timed lyrics first, then the closest length; null when none is.
     */
    fun pickByDuration(arr: JSONArray, durationSec: Int): JSONObject? {
        var best: JSONObject? = null
        var bestScore = Long.MAX_VALUE
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (!JuiceWrldLyrics.isJuiceWrld(o.optString("artistName"))) continue
            val dur = o.optDouble("duration", -1.0)
            if (dur < 0 || abs(dur - durationSec) > MAX_GAP_SEC) continue
            val timed = !o.isNull("syncedLyrics") && o.optString("syncedLyrics").isNotBlank()
            val plain = !o.isNull("plainLyrics") && o.optString("plainLyrics").isNotBlank()
            if (!timed && !plain) continue
            val score = (abs(dur - durationSec) * 1000).toLong() + (if (timed) 0L else 1_000_000L)
            if (score < bestScore) { bestScore = score; best = o }
        }
        return best
    }

    // ── juicewrldapi: the studio transcript ──

    /**
     * The transcript of the session of [title] among [items] (the `results` of
     * `/songs/?category=recording_session`): the one named like it (asides left out), the one whose
     * length is the closest to [durationMs] when the lengths are known; its text as it is (see
     * [cleanLines]), or null when no match has any text.
     */
    fun pickTranscript(items: JSONArray, title: String, durationMs: Long): String? {
        val want = LyricsMatch.key(JuiceWrldLyrics.searchTitle(title))
        if (want.isEmpty()) return null
        var best: String? = null
        var bestScore = Long.MAX_VALUE
        for (i in 0 until items.length()) {
            val o = items.optJSONObject(i) ?: continue
            val text = listOf("lyrics", "transcript", "text").map { o.optString(it) }.firstOrNull { it.isNotBlank() } ?: continue
            val names = listOf(o.optString("name")) + (o.optJSONArray("track_titles")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty())
            val keys = names.map { LyricsMatch.key(JuiceWrldLyrics.searchTitle(it)) }.filter { it.isNotEmpty() }
            val exact = keys.any { it == want }
            if (!exact && keys.none { it.startsWith(want) || want.startsWith(it) }) continue
            val candMs = JuiceWrldLyrics.lengthMs(o.optString("length"))
            val gap = if (durationMs > 0 && candMs > 0) abs(candMs - durationMs) else 0L
            val score = gap + (if (exact) 0L else 100_000_000L)
            if (score < bestScore) { bestScore = score; best = text }
        }
        return best
    }

    // ── Kept on the phone: title + artist + length ──

    private val dir: File? by lazy {
        runCatching { File(com.music.spotui.di.Graph.app.filesDir, "session_lyrics").also { it.mkdirs() } }.getOrNull()
    }

    private fun fileFor(track: LyricsApi.Track, sec: Long): File? {
        val key = "${track.title.trim().lowercase()}|${track.artist.substringBefore(",").trim().lowercase()}|$sec"
        val sha = MessageDigest.getInstance("SHA-1").digest(key.toByteArray())
        return dir?.let { File(it, sha.joinToString("") { b -> "%02x".format(b) } + ".lrc") }
    }

    /** Candidate lengths of the file: its own second first, then the ones around it ([MAX_GAP_SEC]). */
    private fun lengths(durationMs: Long): List<Long> {
        val s = durationMs / 1000
        return listOf(0L, 1L, -1L, 2L, -2L, 3L, -3L).map { s + it }.filter { it > 0 }
    }

    /** The LRC kept for [track] (the same title, artist and length ±[MAX_GAP_SEC] s), or null. */
    fun raw(track: LyricsApi.Track): String? {
        if (track.durationMs <= 0) return null
        for (s in lengths(track.durationMs)) {
            val t = runCatching { fileFor(track, s)?.takeIf { it.exists() }?.readText() }.getOrNull()
            if (!t.isNullOrBlank()) return t
        }
        return null
    }

    fun has(track: LyricsApi.Track) = raw(track) != null

    /** Keeps [lrc] for [track]; false when it holds no timed line or the length is unknown. */
    fun save(track: LyricsApi.Track, lrc: String): Boolean {
        if (track.durationMs <= 0 || LyricsApi.parseLrc(lrc).isEmpty()) return false
        return runCatching {
            com.music.spotui.data.writeTextSafely(fileFor(track, track.durationMs / 1000) ?: return false, lrc)
            true
        }.getOrDefault(false)
    }

    fun remove(track: LyricsApi.Track) {
        if (track.durationMs <= 0) return
        for (s in lengths(track.durationMs)) runCatching { fileFor(track, s)?.delete() }
    }

    /** The lyrics kept for [track], line-synced, or null. */
    fun lyrics(track: LyricsApi.Track): Lyrics? = raw(track)?.let { lrc ->
        LyricsApi.parseLrc(lrc).takeIf { it.isNotEmpty() }?.let { Lyrics(it, synced = true, provider = PROVIDER) }
    }

    // ── Publishing on LRCLIB (proof of work, then POST) ──

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Publishes in the background and tells the user how it went (a toast). The LRC is already kept
     * on the phone by then, so a failure loses nothing.
     */
    fun publishLater(track: LyricsApi.Track, lrc: String, plain: String) {
        scope.launch {
            val result = runCatching { publish(track, lrc, plain) }.getOrElse { PublishResult.Failed(it.message ?: it.javaClass.simpleName) }
            val text = when (result) {
                PublishResult.Done -> "Testo pubblicato su LRCLIB"
                is PublishResult.Failed -> "Pubblicazione su LRCLIB non riuscita (${result.why}): il testo resta salvato sul telefono"
            }
            runCatching {
                val app = com.music.spotui.di.Graph.app
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    android.widget.Toast.makeText(app, text, android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    sealed class PublishResult {
        object Done : PublishResult()
        data class Failed(val why: String) : PublishResult()
    }

    /** `request-challenge`, the proof of work, `publish`. Title and artist as the lookups ask for them. */
    suspend fun publish(track: LyricsApi.Track, lrc: String, plain: String): PublishResult {
        val sec = track.durationMs / 1000
        if (sec <= 0) return PublishResult.Failed("durata sconosciuta")
        val (cCode, cBody) = withContext(Dispatchers.IO) { request("POST", "$LRCLIB/request-challenge", null, null) }
        if (cCode != 200) return PublishResult.Failed("sfida HTTP $cCode")
        val ch = runCatching { JSONObject(cBody) }.getOrNull() ?: return PublishResult.Failed("sfida illeggibile")
        val prefix = ch.optString("prefix")
        val target = ch.optString("target")
        if (prefix.isEmpty() || target.isEmpty()) return PublishResult.Failed("sfida incompleta")
        val nonce = withContext(Dispatchers.Default) { solveChallenge(prefix, target) { isActive } }
            ?: return PublishResult.Failed("prova di lavoro interrotta")
        val body = JSONObject()
            .put("trackName", JuiceWrldLyrics.searchTitle(track.title).ifBlank { track.title })
            .put("artistName", LRCLIB_ARTIST)
            .put("albumName", track.album)
            .put("duration", sec)
            .put("plainLyrics", plain)
            .put("syncedLyrics", lrc)
            .toString()
        val (code, answer) = withContext(Dispatchers.IO) { request("POST", "$LRCLIB/publish", body, "$prefix:$nonce") }
        return if (code == 201 || code == 200) PublishResult.Done
        else PublishResult.Failed("HTTP $code" + runCatching { JSONObject(answer).optString("message") }.getOrNull()?.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty())
    }

    /** The first nonce (0, 1, 2…) for which SHA-256 of "[prefix][nonce]" is not above [target] (hex), or null when [alive] says stop. */
    fun solveChallenge(prefix: String, target: String, alive: () -> Boolean = { true }): Long? {
        val t = hexToBytes(target) ?: return null
        val md = MessageDigest.getInstance("SHA-256")
        var nonce = 0L
        while (true) {
            if (atMost(md.digest((prefix + nonce).toByteArray()), t)) return nonce
            nonce++
            if (nonce and 0xFFFFL == 0L && !alive()) return null
        }
    }

    /** [hash] is not above [target] as an unsigned big-endian number. */
    fun atMost(hash: ByteArray, target: ByteArray): Boolean {
        if (hash.size != target.size) return BigInteger(1, hash) <= BigInteger(1, target)
        for (i in hash.indices) {
            val h = hash[i].toInt() and 0xFF
            val t = target[i].toInt() and 0xFF
            if (h > t) return false
            if (h < t) return true
        }
        return true
    }

    fun hexToBytes(hex: String): ByteArray? {
        val s = hex.trim()
        if (s.isEmpty() || s.length % 2 != 0) return null
        return runCatching { ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() } }.getOrNull()
    }

    private fun request(method: String, url: String, body: String?, token: String?): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = method
            conn.connectTimeout = 10_000
            conn.readTimeout = 20_000
            conn.setRequestProperty("User-Agent", UA)
            conn.setRequestProperty("Accept", "application/json")
            if (token != null) conn.setRequestProperty("X-Publish-Token", token)
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..399) conn.inputStream else conn.errorStream
            code to (stream?.bufferedReader()?.use { it.readText() }.orEmpty())
        } finally {
            conn.disconnect()
        }
    }
}
