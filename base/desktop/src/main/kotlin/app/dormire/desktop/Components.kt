package app.dormire.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.api.MediaCard
import app.myspoti.api.MediaKind
import app.myspoti.api.Track
import app.myspoti.api.best
import kotlinx.coroutines.CancellationException

/** What a screen waits for: loading, the answer, or the reason it failed. */
sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Done<T>(val value: T) : Load<T>
    data class Fail(val message: String) : Load<Nothing>
}

@Composable
fun <T> rememberLoad(key: Any?, block: suspend () -> T): Load<T> {
    val state by produceState<Load<T>>(Load.Loading, key) {
        value = Load.Loading
        value = try {
            Load.Done(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Load.Fail(e.message ?: e.javaClass.simpleName)
        }
    }
    return state
}

@Composable
fun <T> LoadView(load: Load<T>, content: @Composable (T) -> Unit) {
    when (load) {
        Load.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Palette.Accent) }
        is Load.Fail -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(load.message, color = Palette.Destructive, fontSize = 14.sp)
        }
        is Load.Done -> content(load.value)
    }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, color = Palette.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 24.dp, top = 24.dp, bottom = 10.dp))
}

/** A square card (round for artists): cover, title, subtitle. */
@Composable
fun MediaCardView(card: MediaCard, onOpen: (MediaCard) -> Unit) {
    Column(
        Modifier.width(172.dp).clip(RoundedCornerShape(8.dp)).clickable { onOpen(card) }.padding(10.dp),
    ) {
        Cover(card.images.best(300)?.url, 152.dp, round = card.kind == MediaKind.ARTIST)
        Text(card.title, color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp))
        card.subtitle?.takeIf { it.isNotBlank() }?.let {
            Text(it, color = Palette.Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** A song row: number or cover, title, artists, length; the one playing in the accent colour. */
@Composable
fun TrackRow(track: Track, index: Int?, playing: Boolean, showCover: Boolean = false, onPlay: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(onClick = onPlay).padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (index != null) Text("${index + 1}", color = if (playing) Palette.Accent else Palette.Muted, fontSize = 14.sp, modifier = Modifier.width(32.dp))
        if (showCover) {
            Cover(track.album?.images?.best(64)?.url, 40.dp)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(track.name, color = if (playing) Palette.Accent else Palette.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artists.joinToString(", ") { it.name }, color = Palette.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(clock(track.durationMs), color = Palette.Muted, fontSize = 13.sp)
    }
}

/** A pill the person taps to pick one of several (library filters). */
@Composable
fun Pill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(16.dp)).background(if (selected) Palette.Accent else Palette.Raised2).clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(label, color = Palette.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

