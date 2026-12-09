package app.myspoti.spotify

import app.myspoti.engine.NativeEngine
import app.myspoti.spotify.bridge.AdSchedule
import app.myspoti.spotify.bridge.Bridge
import app.myspoti.spotify.bridge.BridgeHost
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Another device is driven (a PS5 picked in the app, a Jam's host): the engine, which only plays on
 * this phone, is not sent the play, skip or previous, or the playback came back to the phone.
 */
class EngineElsewhereTest {
    private class FakeHost : BridgeHost {
        override val messages = MutableSharedFlow<String>(extraBufferCapacity = 64)
        val calls = mutableListOf<String>()
        override suspend fun evaluate(script: String) {
            val m = Regex("""Myspoti\.call\((\d+), "([^"]+)", (.*)\)\.catch""", RegexOption.DOT_MATCHES_ALL).find(script) ?: return
            calls += m.groupValues[2]
            val value = if (m.groupValues[2] == "media.state") """{"paused":true,"muted":false,"level":1,"own":1,"time":0,"active":false}""" else "null"
            messages.emit("""{"type":"result","id":${m.groupValues[1]},"ok":true,"value":$value}""")
        }
        suspend fun post(json: String) = messages.emit(json)
    }

    private class FakeEngine : AccountAudio {
        override var on = true
        override val deviceId = "engine"
        override val now = MutableStateFlow<NativeEngine.Now?>(null)
        override val holdsPlayback get() = now.value != null
        override var mirrors = false
        val calls = mutableListOf<String>()
        override suspend fun play(contextUri: String, trackUri: String?, index: Int?, positionMs: Long?, order: List<String>?, shuffle: Boolean?) { calls += "play $trackUri" }
        override suspend fun pause() { calls += "pause" }
        override suspend fun resume() { calls += "resume" }
        override suspend fun seek(positionMs: Long) { calls += "seek $positionMs" }
        override suspend fun next() { calls += "next" }
        override suspend fun previous() { calls += "previous" }
    }

    private val time = VirtualTime()
    private lateinit var scope: CoroutineScope
    private lateinit var host: FakeHost
    private lateinit var player: SpotifyPlayer
    private lateinit var engine: FakeEngine

    @BeforeEach fun up() {
        AdSchedule.clear()
        scope = time.scope
        host = FakeHost()
        player = SpotifyPlayer(Bridge(host, scope, time::now), scope)
        engine = FakeEngine()
        player.audio = engine
    }

    @AfterEach fun down() { AdSchedule.clear(); scope.cancel() }

    private suspend fun commands() {
        host.post("""{"type":"ready"}""")
        runCatching { player.play("spotify:playlist:C", "spotify:track:A", null, null, null) }
        runCatching { player.next() }
        runCatching { player.previous() }
        runCatching { player.resume() }
    }

    @Test fun `another device driven, the engine is sent nothing`() = time.test {
        player.driveElsewhere = { true }
        commands()
        assertEquals(emptyList<String>(), engine.calls.toList())
    }

    @Test fun `no other device, the engine gets the commands`() = time.test {
        commands()
        assertEquals(listOf("play spotify:track:A", "next", "previous", "resume"), engine.calls.toList())
    }

    @Test fun `the engine holding the playback keeps the commands even if a device is known`() = time.test {
        player.driveElsewhere = { true }
        engine.now.value = NativeEngine.Now(
            uri = "spotify:track:A", name = "A", artists = "X", album = "Al", imageUrl = null, durationMs = 200_000,
            playing = true, positionMs = 0, atMs = time.now(), contextUri = "spotify:playlist:C",
            authors = listOf("spotify:artist:X" to "X"), albumUri = "spotify:album:Y",
        )
        commands()
        assertEquals(listOf("play spotify:track:A", "next", "previous", "resume"), engine.calls.toList())
    }
}
