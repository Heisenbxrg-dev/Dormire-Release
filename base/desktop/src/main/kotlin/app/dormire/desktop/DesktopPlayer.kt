package app.dormire.desktop

import app.myspoti.api.Device
import app.myspoti.api.NowPlaying
import app.myspoti.api.PlayerState
import app.myspoti.api.Repeat
import app.myspoti.api.Track
import app.myspoti.spotify.AccountPlan
import app.myspoti.spotify.SpotifyApi
import app.myspoti.spotify.TransferAfterAd
import app.myspoti.spotify.bridge.AdBlock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import java.util.prefs.Preferences

/**
 * The player of the PC window: the phone app's SongPlayer logic for the Spotify side, with the same rules.
 *
 * - **One command at a time, the newest wins** ([transport]): a tap sent while another is on its way replaces
 *   the ones waiting; a command stuck for 3 s is given up for the newer one.
 * - **Another device took playback** (the Spotify app, a console...) without being picked here: it is pulled
 *   back first ([takeBackPlayback]); a device picked here ([transferTo]) stays; a Jam joined is left alone.
 * - **"Next" taps in a burst** become one jump to the song they add up to, as the Web Player gets out of step otherwise.
 * - **Ads**: the blocker follows the device that plays, a device that is sent the music has its ad muted
 *   (volume to 0 for the break, then back), a transfer asked during an ad waits for its end.
 * - **Every 3 songs on another device** (not the phone, not a Jam): playback goes back to this PC and at once
 *   to the device again (the refresh switch).
 */
class DesktopPlayer(private val api: SpotifyApi, private val scope: CoroutineScope) {
    private val sp get() = api.player

    /** What the page reports (the commands' result, with the ad flag etc. around it). */
    val state: StateFlow<PlayerState?> get() = sp.state
    val adPlaying: StateFlow<Boolean> get() = sp.adPlaying

    private val _devices = MutableStateFlow<List<Device>>(emptyList())
    val devices: StateFlow<List<Device>> get() = _devices

    /** The device playing when it is not this PC. */
    private val _activeDevice = MutableStateFlow<Device?>(null)
    val activeDevice: StateFlow<Device?> get() = _activeDevice

    /** A line to tell the person (a device that did not answer, Spotify limiting this client). */
    private val _notice = MutableStateFlow<String?>(null)
    val notice: StateFlow<String?> get() = _notice
    fun clearNotice() { _notice.value = null }

    /** The volume the bar shows (0..1): the playing device's own, or what the person set. */
    private val _volume = MutableStateFlow(1.0)
    val volume: StateFlow<Double> get() = _volume
    @Volatile private var volumeOf: String? = null
    @Volatile private var volumeHoldUntil = 0L

    private val _shuffle = MutableStateFlow(false)
    val shuffle: StateFlow<Boolean> get() = _shuffle
    private val _repeat = MutableStateFlow(Repeat.OFF)
    val repeat: StateFlow<Repeat> get() = _repeat
    @Volatile private var shuffleWanted: Boolean? = null
    @Volatile private var shuffleWantedUntil = 0L
    @Volatile private var repeatWanted: Repeat? = null
    @Volatile private var repeatWantedUntil = 0L

    private fun now() = System.currentTimeMillis()
    private fun log(line: String) = System.err.println("[dormire] $line")

    // ── Start ──

    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch { runCatching { _volume.value = sp.volume() } ; refreshDevice() }
        // The page's state, with the shuffle and repeat the person just asked for held until the page shows them.
        scope.launch {
            state.collect { s ->
                if (s == null) return@collect
                val holdS = shuffleWanted
                if (holdS != null && (s.shuffle == holdS || now() > shuffleWantedUntil)) shuffleWanted = null
                _shuffle.value = shuffleWanted ?: s.shuffle
                val holdR = repeatWanted
                if (holdR != null && (s.repeat == holdR || now() > repeatWantedUntil)) repeatWanted = null
                _repeat.value = repeatWanted ?: s.repeat
            }
        }
        // A new song: the device list is read again, and the refresh switch counts it.
        scope.launch {
            state.map { it?.item?.uri }.distinctUntilChanged().collect { uri ->
                if (uri == null) return@collect
                refreshDevice()
                countTrackForBounce()
            }
        }
        // The ad blocker acts only while the music is sent from here to another device of the account.
        scope.launch {
            combine(sp.playsElsewhere, _activeDevice.map { it?.id }, api.jam.session) { elsewhere, activeId, jam ->
                AdBlock.activeFor(elsewhere, activeId, chosenRemote, jamMember = jam?.isHost == false)
            }.distinctUntilChanged().collect { on ->
                AdBlock.setActive(on)
                log("ad blocker ${if (on) "on (the music plays on a Connect device sent from here)" else "off"}")
            }
        }
        scope.launch { combine(sp.adPlaying, sp.playsElsewhere) { ad, elsewhere -> ad to elsewhere }.collectLatest { (ad, elsewhere) -> runCatching { onAdChange(ad, elsewhere) } } }
        // Volume: the newest level only, one at a time (a drag asks for dozens a second).
        scope.launch {
            volumeToSend.collect { level ->
                if (level == null) return@collect
                runCatching {
                    val target = _activeDevice.value?.id
                    val sent = target != null && runCatching { api.devices.setVolume(target, level) }.getOrDefault(false)
                    if (!sent) sp.setVolume(level)
                }.onFailure { log("volume failed: ${it.message}") }
            }
        }
    }

    // ── Transport: one command at a time, the newest wins ──

    private val transportLock = Mutex()
    private val transportGen = AtomicInteger()
    @Volatile private var runningTransport: Job? = null
    @Volatile private var runningSince = 0L

    private fun transport(
        pullBack: Boolean = true,
        waitReady: Boolean = true,
        checkAfter: Boolean = false,
        block: suspend () -> Unit,
    ) {
        val gen = transportGen.incrementAndGet()
        runningTransport?.let { job ->
            if (job.isActive && now() - runningSince >= TRANSPORT_STUCK_MS) { log("transport stuck: given up for the newer one"); job.cancel() }
        }
        scope.launch {
            val self = coroutineContext[Job]
            try {
                transportLock.withLock {
                    if (gen != transportGen.get()) return@withLock
                    runningTransport = self
                    runningSince = now()
                    if (waitReady && !api.ready.value && withTimeoutOrNull(READY_WAIT_MS) { api.ready.first { it } } == null) {
                        log("transport dropped: the player page is not ready")
                        return@withLock
                    }
                    if (gen != transportGen.get()) return@withLock
                    val checkLater = pullBack && checkAfter && _activeDevice.value == null
                    if (pullBack && !checkLater && api.ready.value) takeBackPlayback()
                    try {
                        withTimeout(TRANSPORT_TIMEOUT_MS) { block() }
                    } catch (e: TimeoutCancellationException) {
                        log("transport timed out after $TRANSPORT_TIMEOUT_MS ms")
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        log("transport failed: ${e.message}")
                    }
                    if (checkLater && gen == transportGen.get() && api.ready.value) takeBackPlayback()
                }
            } finally {
                if (runningTransport === self) runningTransport = null
            }
        }
    }

    private fun command(onFailure: (Throwable) -> Unit = {}, block: suspend () -> Unit) {
        scope.launch { runCatching { block() }.onFailure { log("command failed: ${it.message}"); onFailure(it) } }
    }

    // ── The person's commands ──

    /** Plays [contextUri] (a playlist, album, artist, Liked Songs...), from [trackUri] when given. */
    fun playContext(contextUri: String, trackUri: String? = null, order: List<String>? = null) {
        cancelBurst()
        transport(waitReady = true, checkAfter = true) { sp.play(contextUri, trackUri, null, null, order) }
    }

    /** A song of the catalogue: in its album, from it. */
    fun playTrack(t: Track) {
        val album = t.album?.uri
        if (album != null) playContext(album, t.uri) else playContext(t.uri)
    }

    fun pause() {
        cancelBurst()
        transport(pullBack = false) { sp.pause() }
        jamFollowUp(wantPaused = true)
    }

    fun resume() {
        transport(checkAfter = true) { sp.resume() }
        jamFollowUp(wantPaused = false)
    }

    fun togglePlay() { if (state.value?.isPaused == false) pause() else resume() }

    fun seekTo(ms: Long) {
        cancelBurst()
        transport(pullBack = false) { sp.seek(ms) }
    }

    fun setShuffle(on: Boolean) {
        shuffleWanted = on; shuffleWantedUntil = now() + HOLD_MS
        _shuffle.value = on
        command { sp.setShuffle(on) }
    }

    fun setRepeat(mode: Repeat) {
        repeatWanted = mode; repeatWantedUntil = now() + HOLD_MS
        _repeat.value = mode
        command { sp.setRepeat(mode) }
    }

    fun skipTo(item: NowPlaying) {
        cancelBurst()
        transport(pullBack = false) { sp.skipTo(item) }
    }

    /**
     * In a Jam this PC controls (the music on the host's device): a play or pause the host has not followed
     * [JAM_FOLLOW_MS] later is sent once more.
     */
    private fun jamFollowUp(wantPaused: Boolean) {
        val jam = api.jam.session.value ?: return
        if (jam.isHost || jam.listensHere) return
        scope.launch {
            delay(JAM_FOLLOW_MS)
            if ((state.value?.isPaused ?: return@launch) == wantPaused) return@launch
            log("jam: the host did not ${if (wantPaused) "pause" else "play"} in ${JAM_FOLLOW_MS / 1000} s, sent again")
            transport(pullBack = false) { if (wantPaused) sp.pause() else sp.resume() }
        }
    }

    // ── Next / previous: taps in a burst become one jump ──

    private var skipSentAt = 0L
    private var burstAt = 0L
    private var burstUpcoming: List<NowPlaying> = emptyList()
    private var burstTaps = 0
    private var pendingSkips = 0
    private var sendSkipsJob: Job? = null
    private var verifyJob: Job? = null
    private var tapSeq = 0

    private fun queueItems(): List<NowPlaying> = api.player.queue.value?.let { it.queued + it.nextUp }.orEmpty()

    fun next() {
        // Spotify is refusing this client its licences: every skip asks for one more and makes the limit last.
        if (sp.licencesHeld) { _notice.value = "Spotify sta limitando questo client: riprova tra poco."; return }
        tapSeq++
        val t = System.currentTimeMillis()
        val sinceSent = t - skipSentAt
        if (t - burstAt > SKIP_BURST_MS && sinceSent >= MIN_SKIP_GAP_MS) {
            burstAt = t
            burstUpcoming = queueItems()
            burstTaps = 1
            pendingSkips = 0
            skipSentAt = t
            // A song that ends while the skip waits its turn is left by the page on its own: the skip is for the song tapped on.
            val tappedOn = state.value?.item?.uri
            transport(checkAfter = true, pullBack = false) {
                val nowOn = state.value?.item?.uri
                if (tappedOn != null && nowOn != null && nowOn != tappedOn) { log("next not sent: the song it was tapped on had already ended"); return@transport }
                sp.next()
            }
            return
        }
        burstAt = t
        if (burstTaps == 0 || burstUpcoming.isEmpty()) { burstUpcoming = queueItems(); burstTaps = 0 }
        burstTaps++
        pendingSkips++
        sendSkipsJob?.cancel()
        sendSkipsJob = scope.launch { delay(maxOf(SKIP_BURST_MS, MIN_SKIP_GAP_MS - sinceSent)); sendSkips() }
    }

    private fun sendSkips() {
        if (pendingSkips <= 0) return
        pendingSkips = 0
        skipSentAt = System.currentTimeMillis()
        val target = burstUpcoming.getOrNull(burstTaps - 1)
        log("next taps merged: $burstTaps skips${if (target != null) " in one jump to ${target.name}" else ", sent as a plain next"}")
        transport(checkAfter = true, pullBack = false) { if (target == null) sp.next() else sp.skipTo(target) }
        if (target != null) {
            val context = state.value?.contextUri.orEmpty()
            val tap = tapSeq
            verifyJob?.cancel()
            verifyJob = scope.launch {
                delay(BURST_VERIFY_MS)
                // Where the burst landed is checked: the page can land one song past the target.
                if (tap != tapSeq || state.value?.isPaused != false) return@launch
                if (state.value?.item?.uri == target.uri || context.isBlank() || target.provider == "queue") return@launch
                log("skips landed on another song than ${target.name}: it is played by name")
                transport { sp.play(context, target.uri, null, null, null) }
            }
        }
    }

    fun previous() {
        cancelBurst()
        skipSentAt = System.currentTimeMillis()
        transport(checkAfter = true, pullBack = false) { sp.previous() }
    }

    /** Something else than "next" (a pick, a pause, a seek, a previous): the burst's pending skips are dropped. */
    private fun cancelBurst() {
        tapSeq++
        pendingSkips = 0
        burstTaps = 0
        burstAt = 0L
        burstUpcoming = emptyList()
        sendSkipsJob?.cancel()
        verifyJob?.cancel()
    }

    // ── Devices ──

    /** The other device picked here to play on; null: this PC. Kept for a day over a restart. */
    private val prefs: Preferences get() = Preferences.userRoot().node("dormire/connect")
    @Volatile private var chosen: String? = null
    @Volatile private var chosenLoaded = false
    private var chosenRemote: String?
        get() {
            if (!chosenLoaded) {
                chosenLoaded = true
                chosen = runCatching { prefs.get("device", null)?.takeIf { now() - prefs.getLong("at", 0L) < CHOSEN_KEEP_MS } }.getOrNull()
            }
            return chosen
        }
        set(value) {
            chosenLoaded = true
            chosen = value
            runCatching { if (value == null) prefs.remove("device") else prefs.put("device", value); prefs.putLong("at", now()) }
        }

    /** The id of the device picked here, for the screens' check mark. */
    val chosenDeviceId: String? get() = chosenRemote

    /** Reads the device list (the picker opens: it asks Spotify to look again first). */
    suspend fun loadDevices(): List<Device> {
        runCatching { api.devices.refresh() }
        val list = api.devices.devices.value.sortedWith(compareByDescending<Device> { it.local }.thenBy { it.name })
        _devices.value = list
        _activeDevice.value = list.firstOrNull { it.active && !it.local }
        return list
    }

    private fun refreshDevice() {
        scope.launch {
            runCatching { api.devices.refresh() }
            val list = api.devices.devices.value
            _devices.value = list
            val active = list.firstOrNull { it.active }
            _activeDevice.value = active?.takeIf { !it.local }
            // A negative volume is a device with a fixed one; nor the 0 of a device muted for an ad.
            active?.volume?.takeIf { it >= 0 }?.let {
                if (now() > volumeHoldUntil && !muting) { _volume.value = it.coerceIn(0.0, 1.0); volumeOf = active.id }
            }
        }
    }

    /**
     * Another device took playback without being picked here: the music comes back to this PC first
     * (a free account's commands are refused by that device). A Jam joined here is left alone.
     */
    private suspend fun takeBackPlayback() {
        withTimeoutOrNull(DEVICES_WAIT_MS) { runCatching { api.devices.refresh() } }
        val active = api.devices.devices.value.firstOrNull { it.active }
        _activeDevice.value = active?.takeIf { !it.local }
        val remote = _activeDevice.value ?: return
        if (remote.id == chosenRemote) return
        if (api.jam.session.value == null) withTimeoutOrNull(1_500) { runCatching { api.jam.refresh() } }
        if (remote.id.startsWith("social-connect") || api.jam.session.value?.isHost == false) { log("playback on ${remote.name} in a Jam: left there"); return }
        log("playback taken by ${remote.name}: pulled back here")
        // A pull-back can land at 0:00: the position is put back only when the same item really rolled back.
        val before = state.value?.let { s -> s.item?.uri?.let { uri -> uri to s.positionAt(now()) } }
        val pulled = withTimeoutOrNull(PULL_BACK_WAIT_MS) { runCatching { api.devices.pullHere() } }
        if (pulled?.isSuccess != true) log("pull here failed: ${pulled?.exceptionOrNull()?.message ?: "no answer"}")
        // No answer: the page's Connect layer waits on that device and holds every later command.
        if (pulled == null) { log("pull here hangs: player page reloaded"); runCatching { sp.reloadPage() } }
        _activeDevice.value = null
        delay(PULL_BACK_SETTLE_MS)
        before?.let { (uri, pos) ->
            val s = state.value
            val at = s?.positionAt(now()) ?: return@let
            if (s.item?.uri == uri && pos > 3_000 && at < pos - 3_000) { log("playback came back at $at ms on the same item: back to $pos ms"); runCatching { sp.seek(pos) } }
        }
    }

    private val transferAfterAd by lazy { TransferAfterAd(scope, sp.adPlaying, log = { log("connect: $it") }) }

    /** Moves playback to [device] (Spotify Connect); during an ad, once it is over. */
    fun transferTo(device: Device) {
        transferAfterAd.run(device.name) { transferNow(device) }
    }

    private fun transferNow(device: Device) {
        chosenRemote = if (device.local) null else device.id
        _activeDevice.value = if (device.local) null else device
        command(onFailure = { transferFailed(device) }) {
            if (device.local) api.devices.pullHere() else api.devices.transfer(device.id)
        }
    }

    /** A transfer Spotify did not take (no such device any more, a speaker asleep): back on this PC, and the person is told. */
    private fun transferFailed(device: Device) {
        if (device.local || chosenRemote != device.id) return
        chosenRemote = null
        _activeDevice.value = null
        _notice.value = "${device.name} non risponde: la musica resta su questo PC."
    }

    // ── Every 3 songs on another device: back to this PC and at once to the device again ──

    private var bounceCount = 0
    @Volatile private var bouncing = false

    private fun countTrackForBounce() {
        val id = chosenRemote
        if (id == null || id.startsWith("social-connect") || api.jam.session.value != null) { bounceCount = 0; return }
        if (bouncing) return
        if (++bounceCount < BOUNCE_EVERY) return
        // Paused or an ad on: tried again at the next song.
        if (state.value?.isPaused != false || sp.adPlaying.value) return
        bounceCount = 0
        bouncing = true
        scope.launch {
            try {
                runCatching { api.devices.refresh() }
                val remote = api.devices.devices.value.firstOrNull { it.active && !it.local && it.id == id } ?: return@launch
                if (api.jam.session.value != null) return@launch
                log("bounce: ${remote.name} -> PC -> ${remote.name}")
                val song = state.value?.item?.uri
                withTimeoutOrNull(PULL_BACK_WAIT_MS) { runCatching { api.devices.pullHere() } }
                var back = false
                var attempt = 0
                while (!back && attempt < BOUNCE_TRIES) {
                    attempt++
                    delay(BOUNCE_GAP_MS * attempt)
                    if (api.jam.session.value != null) break
                    val sent = withTimeoutOrNull(PULL_BACK_WAIT_MS) { runCatching { api.devices.transfer(remote.id) } }
                    if (sent?.isSuccess != true) { log("bounce: try $attempt, transfer to ${remote.name} failed (${sent?.exceptionOrNull()?.message?.take(80) ?: "no answer"})"); continue }
                    delay(BOUNCE_GAP_MS)
                    runCatching { api.devices.refresh() }
                    back = api.devices.devices.value.firstOrNull { it.active }?.id == remote.id
                    if (!back) log("bounce: try $attempt, ${remote.name} is not the active device yet")
                }
                if (back) {
                    val st = state.value
                    if (st != null && st.isPaused && st.item?.uri == song) runCatching { sp.resume() }
                    log("bounce: back on ${remote.name}")
                } else log("bounce: ${remote.name} did not take the playback back after $BOUNCE_TRIES tries")
            } finally {
                bouncing = false
            }
        }
    }

    // ── Volume ──

    private val volumeToSend = MutableStateFlow<Double?>(null)

    /** The volume bar: [level] 0..1 of the device that plays. */
    fun setVolume(level: Double) {
        val v = level.coerceIn(0.0, 1.0)
        _volume.value = v
        volumeOf = _activeDevice.value?.id
        volumeHoldUntil = now() + 1_500
        // A device muted for an ad is at 0 whatever the bar says: the person's level stands.
        if (userSetVolumeDuringMute()) scope.launch { runCatching { sp.setVolume(v) } }
        volumeToSend.value = v
    }

    // ── Ads on a device the music was sent to: muted for the break, the level back after ──

    private class Muted(val deviceId: String, val level: Double, val at: Long)
    @Volatile private var muted: Muted? = null
    @Volatile private var owed: Muted? = null
    private val setAside = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val muting: Boolean get() = muted != null

    private fun userSetVolumeDuringMute(): Boolean {
        val m = muted ?: owed?.takeIf { it.deviceId == _activeDevice.value?.id } ?: return false
        if (muted === m) muted = null
        if (owed === m) owed = null
        log("volume set by the person during the ad: left to them")
        return true
    }

    private suspend fun onAdChange(ad: Boolean, elsewhere: Boolean) {
        // Premium: Spotify sends no ads, so nothing is muted here.
        if (AccountPlan.isPremium) return
        muted?.let { m ->
            if (ad) { holdUntilTooLong(m); return }
            restore(m, "break over")
            return
        }
        owed?.let { o ->
            if (!elsewhere || ad) return@let
            runCatching { api.devices.refresh() }
            val activeId = api.devices.devices.value.firstOrNull { it.active }?.id
            if (o.deviceId == activeId && now() - o.at < OWED_MAX_AGE_MS) {
                runCatching { sp.setVolume(o.level) }.onSuccess { if (owed === o) owed = null; log("level put back on a device muted for an earlier ad") }
            } else if (now() - o.at >= OWED_MAX_AGE_MS) owed = null
        }
        if (!ad || !elsewhere) return
        runCatching { api.devices.refresh() }
        val active = api.devices.devices.value.firstOrNull { it.active && !it.local } ?: return
        val reported = active.volume
        val level = when {
            reported == null -> volume.value.takeIf { volumeOf == active.id && it > 0 }
            reported <= 0.0 -> null
            else -> reported.coerceAtMost(1.0)
        }
        val jamMember = api.jam.session.value?.isHost == false
        val mutes = AdBlock.activeFor(elsewhere, active.id, chosenRemote, jamMember, premium = false) && level != null && level > 0.0 && active.id !in setAside
        if (!mutes) return
        val m = Muted(active.id, level!!, now())
        muted = m
        if (runCatching { sp.setVolume(0.0) }.isFailure) { muted = null; log("ad on a ${active.type.lowercase()}: volume not set"); return }
        log("ad on a ${active.type.lowercase()}: muted for the break")
        holdUntilTooLong(m)
    }

    /** Returns only when the break is cut short by the next change; past [MAX_MUTE_MS] the sound comes back. */
    private suspend fun holdUntilTooLong(m: Muted) {
        val left = MAX_MUTE_MS - (now() - m.at)
        if (left > 0) delay(left)
        if (muted !== m) return
        setAside.add(m.deviceId)
        restore(m, "the ad still on after ${MAX_MUTE_MS / 1000} s, this device is no longer muted")
    }

    private suspend fun restore(m: Muted, why: String) = withContext(NonCancellable) {
        if (muted !== m) return@withContext
        muted = null
        runCatching { api.devices.refresh() }
        val activeId = api.devices.devices.value.firstOrNull { it.active }?.id
        if (activeId != m.deviceId) { owed = m; log("$why: the device no longer plays, its level is put back when it does"); return@withContext }
        if (runCatching { sp.setVolume(m.level) }.isSuccess) log("$why: level put back") else { owed = m; log("$why: level not put back, tried again later") }
    }

    private companion object {
        const val TRANSPORT_TIMEOUT_MS = 15_000L
        const val TRANSPORT_STUCK_MS = 3_000L
        const val READY_WAIT_MS = 30_000L
        const val SKIP_BURST_MS = 350L
        const val MIN_SKIP_GAP_MS = 2_000L
        const val BURST_VERIFY_MS = 2_500L
        const val HOLD_MS = 2_500L
        const val JAM_FOLLOW_MS = 3_000L
        const val PULL_BACK_SETTLE_MS = 600L
        const val PULL_BACK_WAIT_MS = 6_000L
        const val DEVICES_WAIT_MS = 2_000L
        const val CHOSEN_KEEP_MS = 24 * 3600_000L
        const val BOUNCE_EVERY = 3
        const val BOUNCE_TRIES = 4
        const val BOUNCE_GAP_MS = 500L
        const val MAX_MUTE_MS = 90_000L
        const val OWED_MAX_AGE_MS = 24 * 3600_000L
    }
}
