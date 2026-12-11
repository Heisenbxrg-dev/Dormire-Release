package app.dormire.desktop

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The Chrome that plays Spotify: started here with its own profile (the sign-in is kept between runs, the
 * everyday Chrome is left alone) and a DevTools port, which :host-cdp drives. One already listening on the
 * port is used as it is.
 */
object ChromeLauncher {
    const val PORT = 9222
    const val URL = "http://localhost:$PORT"

    private val http = OkHttpClient.Builder().connectTimeout(1, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).build()

    /** The process started by [launch]; null when Chrome was already there. */
    @Volatile var started: Process? = null
        private set

    fun profileDir(): File {
        val base = System.getenv("LOCALAPPDATA")?.let { File(it, "Dormire") } ?: File(System.getProperty("user.home"), ".dormire")
        return File(base, "chrome-profile").apply { mkdirs() }
    }

    /** Chrome, else Edge (the same engine, Widevine included), in the places Windows keeps them; on Linux, by name. */
    fun find(): File? {
        val env = listOf("ProgramFiles", "ProgramFiles(x86)", "LOCALAPPDATA").mapNotNull { System.getenv(it) }
        val windows = env.flatMap { listOf(
            "$it\\Google\\Chrome\\Application\\chrome.exe",
            "$it\\Microsoft\\Edge\\Application\\msedge.exe",
        ) }
        val others = listOf("/usr/bin/google-chrome", "/usr/bin/google-chrome-stable", "/usr/bin/chromium", "/usr/bin/chromium-browser",
            "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome")
        return (windows + others).map(::File).firstOrNull { it.isFile }
    }

    fun isUp(): Boolean = runCatching {
        http.newCall(Request.Builder().url("$URL/json/version").build()).execute().use { it.isSuccessful }
    }.getOrDefault(false)

    fun launch(exe: File) {
        started = ProcessBuilder(
            exe.path,
            "--remote-debugging-port=$PORT",
            "--remote-allow-origins=*",
            "--user-data-dir=${profileDir().path}",
            "--no-first-run", "--no-default-browser-check",
            "https://open.spotify.com/",
        ).redirectErrorStream(true).start()
    }

    /** Closes the Chrome that this app started (not one that was there before). */
    fun stop() {
        started?.destroy()
        started = null
    }
}
