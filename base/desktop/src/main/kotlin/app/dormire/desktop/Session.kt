package app.dormire.desktop

import app.myspoti.api.MyspotiApi
import app.myspoti.host.cdp.CdpHost
import app.myspoti.spotify.SpotifyApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

sealed interface SessionStatus {
    data class Starting(val message: String) : SessionStatus
    /** The Web Player in the Chrome window is not signed in: the person does it there, once. */
    data object NeedsLogin : SessionStatus
    data class Failed(val message: String) : SessionStatus
    data class Ready(val api: MyspotiApi, val player: DesktopPlayer) : SessionStatus
}

/**
 * Brings the Spotify engine up: finds or starts the Chrome, attaches to its Web Player, waits for the
 * sign-in when there is none yet. [scope] runs the engine's own work as well (use a background scope).
 */
class Session(private val scope: CoroutineScope) {
    private val _status = MutableStateFlow<SessionStatus>(SessionStatus.Starting("Avvio…"))
    val status: StateFlow<SessionStatus> get() = _status
    private var job: Job? = null
    @Volatile private var host: CdpHost? = null

    fun start() {
        job?.cancel()
        job = scope.launch(Dispatchers.Default) {
            try {
                run()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _status.value = SessionStatus.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun close() {
        job?.cancel()
        runCatching { host?.close() }
        ChromeLauncher.stop()
    }

    private suspend fun run() {
        _status.value = SessionStatus.Starting("Cerco Chrome…")
        if (!ChromeLauncher.isUp()) {
            val exe = ChromeLauncher.find() ?: error("Non trovo Google Chrome (né Edge). Installalo e riprova.")
            _status.value = SessionStatus.Starting("Avvio Chrome…")
            ChromeLauncher.launch(exe)
            withTimeout(45_000) { while (!ChromeLauncher.isUp()) delay(500) }
        }
        _status.value = SessionStatus.Starting("Collego Spotify…")
        val h = CdpHost.connect(ChromeLauncher.URL)
        host = h
        val api = SpotifyApi(h, scope)
        loadPage(h, api)
        val ready = withTimeoutOrNull(15_000) { api.awaitReady(); true } == true
        if (!(ready && signedIn(api))) {
            _status.value = SessionStatus.NeedsLogin
            while (!signedIn(api)) delay(2_000)
            _status.value = SessionStatus.Starting("Accesso riuscito, carico…")
            loadPage(h, api)
            withTimeout(60_000) { api.awaitReady() }
        }
        _status.value = SessionStatus.Ready(api, DesktopPlayer(api, scope).also { it.start() })
    }

    /** Reloads the Web Player page and re-injects the bridge once it has loaded. */
    private suspend fun loadPage(h: CdpHost, api: SpotifyApi) = coroutineScope {
        // Listening before the reload: a load that comes first would be missed.
        val loaded = async(start = CoroutineStart.UNDISPATCHED) { h.awaitLoad() }
        h.reload()
        withTimeout(30_000) { loaded.await() }
        api.onPageLoaded()
    }

    private suspend fun signedIn(api: SpotifyApi): Boolean =
        withTimeoutOrNull(10_000) { runCatching { api.isSignedIn() }.getOrDefault(false) } == true
}
