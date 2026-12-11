package app.dormire.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.api.Repeat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The bar under the window: what plays, the transport buttons, the position, the device and the volume. */
@Composable
fun PlayerBar(player: DesktopPlayer) {
    val state by player.state.collectAsState()
    val shuffle by player.shuffle.collectAsState()
    val repeat by player.repeat.collectAsState()
    val volume by player.volume.collectAsState()
    val ad by player.adPlaying.collectAsState()
    val activeDevice by player.activeDevice.collectAsState()
    val notice by player.notice.collectAsState()
    val scope = rememberCoroutineScope()
    val item = state?.item
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(500) } }
    LaunchedEffect(notice) { if (notice != null) { delay(6_000); player.clearNotice() } }
    var dragging by remember { mutableStateOf<Float?>(null) }
    var picking by remember { mutableStateOf(false) }

    val paused = state?.isPaused ?: true
    val duration = item?.durationMs ?: 0L
    val fraction = dragging ?: if (duration > 0) ((state?.positionAt(now) ?: 0L).toFloat() / duration).coerceIn(0f, 1f) else 0f

    Column(Modifier.fillMaxWidth().background(Palette.Panel)) {
        notice?.let { Text(it, color = Palette.Accent, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) }
        Row(Modifier.fillMaxWidth().height(92.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            // What plays.
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Cover(item?.imageUrl, 60.dp)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(if (ad) "Pubblicità" else item?.name ?: "Niente in riproduzione", color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (ad) "" else item?.artists?.joinToString(", ") { it.name } ?: "", color = Palette.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    activeDevice?.let { Text("In riproduzione su ${it.name}", color = Palette.Accent, fontSize = 11.sp, maxLines = 1) }
                }
            }
            // Transport and position.
            Column(Modifier.weight(1.4f), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Icon(Icons.Filled.Shuffle, "Casuale", tint = if (shuffle) Palette.Accent else Palette.Muted,
                        modifier = Modifier.size(22.dp).clickable { player.setShuffle(!shuffle) })
                    Icon(Icons.Filled.SkipPrevious, "Precedente", tint = Palette.Text, modifier = Modifier.size(28.dp).clickable { player.previous() })
                    Box(
                        Modifier.size(40.dp).clip(CircleShape).background(Color.White).clickable { player.togglePlay() },
                        contentAlignment = Alignment.Center,
                    ) { Icon(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause, if (paused) "Riproduci" else "Pausa", tint = Color.Black, modifier = Modifier.size(26.dp)) }
                    Icon(Icons.Filled.SkipNext, "Successivo", tint = Palette.Text, modifier = Modifier.size(28.dp).clickable { player.next() })
                    Icon(if (repeat == Repeat.TRACK) Icons.Filled.RepeatOne else Icons.Filled.Repeat, "Ripeti",
                        tint = if (repeat == Repeat.OFF) Palette.Muted else Palette.Accent,
                        modifier = Modifier.size(22.dp).clickable {
                            player.setRepeat(when (repeat) { Repeat.OFF -> Repeat.CONTEXT; Repeat.CONTEXT -> Repeat.TRACK; Repeat.TRACK -> Repeat.OFF })
                        })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(clock((fraction * duration).toLong()), color = Palette.Muted, fontSize = 11.sp, modifier = Modifier.width(40.dp))
                    Slider(
                        value = fraction, onValueChange = { dragging = it },
                        onValueChangeFinished = { dragging?.let { f -> player.seekTo((f * duration).toLong()) }; dragging = null },
                        enabled = duration > 0 && !ad,
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Palette.Accent, inactiveTrackColor = Palette.Raised3),
                        modifier = Modifier.weight(1f).height(20.dp),
                    )
                    Text(clock(duration), color = Palette.Muted, fontSize = 11.sp, modifier = Modifier.width(40.dp).padding(start = 8.dp))
                }
            }
            // Device and volume.
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                Box {
                    Icon(Icons.Filled.Devices, "Dispositivi", tint = if (activeDevice != null) Palette.Accent else Palette.Muted,
                        modifier = Modifier.size(24.dp).clickable { picking = true; scope.launch { runCatching { player.loadDevices() } } })
                    val devices by player.devices.collectAsState()
                    DropdownMenu(expanded = picking, onDismissRequest = { picking = false }, containerColor = Palette.Raised3) {
                        if (devices.isEmpty()) DropdownMenuItem(text = { Text("Nessun dispositivo trovato", color = Palette.Muted) }, onClick = { picking = false })
                        devices.forEach { d ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(if (d.local) "${d.name} (questo PC)" else d.name, color = Palette.Text, fontSize = 14.sp)
                                        Text(d.type, color = Palette.Muted, fontSize = 11.sp)
                                    }
                                },
                                trailingIcon = { if (d.active) Icon(Icons.Filled.Check, null, tint = Palette.Accent) },
                                onClick = { picking = false; player.transferTo(d) },
                            )
                        }
                    }
                }
                Icon(Icons.Filled.VolumeUp, "Volume", tint = Palette.Muted, modifier = Modifier.padding(start = 14.dp).size(20.dp))
                Slider(
                    value = volume.toFloat(), onValueChange = { player.setVolume(it.toDouble()) },
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Palette.Accent, inactiveTrackColor = Palette.Raised3),
                    modifier = Modifier.width(110.dp).height(20.dp),
                )
            }
        }
    }
}
