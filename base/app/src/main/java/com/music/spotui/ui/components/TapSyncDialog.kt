package com.music.spotui.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.music.spotui.data.api.LyricsApi
import com.music.spotui.data.api.SessionLyrics
import com.music.spotui.di.Graph
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone
import kotlinx.coroutines.delay

/**
 * "Sincronizza testo": the song plays and the user times its lines by hand. Each press of
 * "SYNC RIGA" (or of the volume-down key) writes the player's position as the start of the current
 * line and moves to the next; "Indietro" (volume up) takes the last one back and returns the song
 * a few seconds so the line can be timed again. The result is an LRC ([SessionLyrics.buildLrc]), kept
 * on the phone ([SessionLyrics.save]) and, when asked and every line is timed, published on LRCLIB.
 *
 * [initialLines] are the lines to time: the plain text of the lyrics shown (a studio transcript, say).
 * [onSaved] is called after a save, for the caller to load the song's lyrics again.
 */
@Composable
fun TapSyncDialog(track: LyricsApi.Track, initialLines: List<String>, onClose: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val lines = remember(initialLines) { SessionLyrics.cleanLines(initialLines.joinToString("\n")) }
    val times: SnapshotStateList<Long> = remember { mutableStateListOf() }
    var publish by remember { mutableStateOf(true) }
    var shown by remember { mutableLongStateOf(0L) }
    val playing = Graph.currentSongState.playingState.value
    val complete = lines.isNotEmpty() && times.size == lines.size

    // What is heard, as the lyrics screen reads it (Bluetooth plays a little later than the player).
    fun heard(): Long = (SongPlayer.getCurrentPosition() - com.music.spotui.di.OutputLag.ms()).coerceAtLeast(0L)

    LaunchedEffect(Unit) { while (true) { shown = heard(); delay(200) } }

    fun sync() {
        if (times.size >= lines.size) return
        // A line never starts before the one above it.
        times.add(maxOf(heard(), times.lastOrNull() ?: 0L))
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun back() {
        if (times.isEmpty()) return
        val removed = times.removeAt(times.lastIndex)
        // A few seconds before that line, to time it again.
        SongPlayer.seekTo((removed + com.music.spotui.di.OutputLag.ms() - 3_000L).coerceAtLeast(0L))
    }

    fun seekBy(deltaMs: Long) {
        val to = (SongPlayer.getCurrentPosition() + deltaMs).coerceAtLeast(0L)
        SongPlayer.seekTo(to)
    }

    fun save() {
        if (times.isEmpty()) return
        val lrc = SessionLyrics.buildLrc(lines, times.toList())
        if (!SessionLyrics.save(track, lrc)) {
            Toast.makeText(context, "Impossibile salvare il testo (durata del brano sconosciuta?)", Toast.LENGTH_LONG).show()
            return
        }
        if (publish && complete) SessionLyrics.publishLater(track, lrc, lines.joinToString("\n"))
        Toast.makeText(context, "Testo sincronizzato salvato", Toast.LENGTH_SHORT).show()
        onSaved()
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val accent = AppAccent
    val listState = rememberLazyListState()
    LaunchedEffect(times.size) { listState.animateScrollToItem((times.size - 2).coerceAtLeast(0)) }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(tone(0xFF140A0C))
                .focusRequester(focus)
                .focusable()
                .onPreviewKeyEvent { ev ->
                    val volume = ev.key == Key.VolumeDown || ev.key == Key.VolumeUp
                    if (!volume) return@onPreviewKeyEvent false
                    // Volume down times the line, volume up takes one back; the volume itself stays as it is.
                    if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) {
                        if (ev.key == Key.VolumeDown) sync() else back()
                    }
                    true
                },
        ) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Sincronizza testo", color = AppText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text(
                            "${track.title} · ${formatClock(track.durationMs)}  —  ${times.size}/${lines.size} righe",
                            color = AppMuted, fontSize = 12.sp, maxLines = 1,
                        )
                    }
                    TextButton(onClick = onClose) { Text("Chiudi", color = AppMuted) }
                }
                Text(
                    "Premi SYNC RIGA nel momento in cui inizia la riga evidenziata. " +
                        "Tasti volume: giù = sync, su = indietro.",
                    color = AppMuted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp),
                )

                if (lines.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("Non c'è nessun testo da sincronizzare per questo brano.", color = AppMuted)
                    }
                } else LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth()) {
                    itemsIndexed(lines) { i, text ->
                        val done = i < times.size
                        val current = i == times.size
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
                                .background(if (current) accent.copy(alpha = 0.18f) else Color.Transparent, RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Text(
                                if (done) SessionLyrics.stamp(times[i]).trim('[', ']') else "",
                                color = accent, fontSize = 11.sp, modifier = Modifier.padding(end = 10.dp).height(16.dp),
                            )
                            Text(
                                text, modifier = Modifier.weight(1f),
                                color = if (current) AppText else if (done) AppMuted else AppText.copy(alpha = 0.7f),
                                fontSize = if (current) 20.sp else 16.sp,
                                fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    }
                }

                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { seekBy(-5_000L) }) { Text("−5 s", color = AppText) }
                    Text(formatClock(shown), color = AppMuted, fontSize = 14.sp)
                    TextButton(onClick = { if (playing) SongPlayer.pause() else SongPlayer.play() }) {
                        Text(if (playing) "Pausa" else "Play", color = accent, fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = { seekBy(5_000L) }) { Text("+5 s", color = AppText) }
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { back() }, enabled = times.isNotEmpty(), modifier = Modifier.height(72.dp)) {
                        Text("Indietro", color = AppText)
                    }
                    Button(
                        onClick = { sync() },
                        enabled = lines.isNotEmpty() && times.size < lines.size,
                        colors = ButtonDefaults.buttonColors(containerColor = accent),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.weight(1f).height(72.dp),
                    ) { Text("SYNC RIGA", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White) }
                }
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = publish && complete, onCheckedChange = { publish = it }, enabled = complete,
                        colors = CheckboxDefaults.colors(checkedColor = accent),
                    )
                    Text(
                        if (complete) "Pubblica su LRCLIB (visibile a tutti gli utenti)" else "Pubblicazione su LRCLIB: solo con tutte le righe sincronizzate",
                        color = AppMuted, fontSize = 12.sp,
                    )
                }
                Button(
                    onClick = { save() }, enabled = times.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = accent.copy(alpha = 0.85f)),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (complete) "Salva" else "Salva (${times.size}/${lines.size} righe)", color = Color.White) }
            }
        }
    }
}

private fun formatClock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0L)
    return "%d:%02d".format(s / 60, s % 60)
}
