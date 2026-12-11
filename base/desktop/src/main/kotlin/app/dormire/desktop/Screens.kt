package app.dormire.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.myspoti.api.HomeFilter
import app.myspoti.api.LibraryFilter
import app.myspoti.api.LibrarySort
import app.myspoti.api.MediaCard
import app.myspoti.api.MediaKind
import app.myspoti.api.MyspotiApi
import app.myspoti.api.Track
import app.myspoti.api.best
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The pages of the window; [Detail] is a playlist, album, artist or Liked Songs opened from a card or a row. */
sealed interface Screen {
    data object Home : Screen
    data object Search : Screen
    data object Library : Screen
    data class Detail(val uri: String, val kind: MediaKind, val title: String, val image: String?) : Screen
}

/** What the screens ask of the window: open something, play something. */
class Actions(val api: MyspotiApi, val player: DesktopPlayer, val push: (Screen) -> Unit, val back: () -> Unit) {
    fun open(uri: String, kind: MediaKind, title: String, image: String?, scope: kotlinx.coroutines.CoroutineScope) {
        when (kind) {
            MediaKind.PLAYLIST, MediaKind.ALBUM, MediaKind.ARTIST, MediaKind.COLLECTION -> push(Screen.Detail(uri, kind, title, image))
            MediaKind.TRACK -> scope.launch { runCatching { player.playTrack(api.catalog.track(uri)) } }
            else -> Unit
        }
    }

}

@Composable
fun HomeScreen(actions: Actions) {
    val scope = rememberCoroutineScope()
    val load = rememberLoad("home") { actions.api.home.feed(HomeFilter.ALL, 12) }
    LoadView(load) { feed ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Text(feed.greeting, color = Palette.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(24.dp, 24.dp, 24.dp, 0.dp))
            }
            items(feed.shelves.filter { it.items.isNotEmpty() }) { shelf ->
                shelf.title?.let { SectionTitle(it) }
                LazyRow(contentPadding = PaddingValues(horizontal = 14.dp)) {
                    items(shelf.items) { card -> MediaCardView(card) { actions.open(it.uri, it.kind, it.title, it.images.best(300)?.url, scope) } }
                }
            }
        }
    }
}

@Composable
fun SearchScreen(actions: Actions) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    // The search runs a moment after the last key, not at every one.
    androidx.compose.runtime.LaunchedEffect(text) { delay(350); query = text.trim() }
    val state = actions.player.state.collectAsState().value
    Column(Modifier.fillMaxSize()) {
        TextField(
            value = text, onValueChange = { text = it }, singleLine = true,
            placeholder = { Text("Cosa vuoi ascoltare?", color = Palette.Muted) },
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Palette.Raised3, unfocusedContainerColor = Palette.Raised3,
                focusedTextColor = Palette.Text, unfocusedTextColor = Palette.Text, cursorColor = Palette.Accent,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            ),
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth().padding(24.dp, 20.dp, 24.dp, 8.dp),
        )
        if (query.isBlank()) return@Column
        val load = rememberLoad(query) { actions.api.search.all(query, 12) }
        LoadView(load) { r ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (r.tracks.items.isNotEmpty()) {
                    item { SectionTitle("Brani") }
                    items(r.tracks.items) { t ->
                        TrackRow(t, null, state?.item?.uri == t.uri, showCover = true) { actions.player.playTrack(t) }
                    }
                }
                if (r.artists.items.isNotEmpty()) {
                    item { SectionTitle("Artisti") }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 14.dp)) {
                            items(r.artists.items) { a ->
                                MediaCardView(MediaCard(a.uri, MediaKind.ARTIST, a.name, "Artista", a.images)) {
                                    actions.open(a.uri, MediaKind.ARTIST, a.name, a.images.best(300)?.url, scope)
                                }
                            }
                        }
                    }
                }
                if (r.albums.items.isNotEmpty()) {
                    item { SectionTitle("Album") }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 14.dp)) {
                            items(r.albums.items) { a ->
                                MediaCardView(MediaCard(a.uri, MediaKind.ALBUM, a.name, a.artists.joinToString(", ") { it.name }, a.images)) {
                                    actions.open(a.uri, MediaKind.ALBUM, a.name, a.images.best(300)?.url, scope)
                                }
                            }
                        }
                    }
                }
                if (r.playlists.items.isNotEmpty()) {
                    item { SectionTitle("Playlist") }
                    item {
                        LazyRow(contentPadding = PaddingValues(horizontal = 14.dp)) {
                            items(r.playlists.items) { p ->
                                MediaCardView(MediaCard(p.uri, MediaKind.PLAYLIST, p.name, p.owner, p.images)) {
                                    actions.open(p.uri, MediaKind.PLAYLIST, p.name, p.images.best(300)?.url, scope)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LibraryScreen(actions: Actions) {
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    Column(Modifier.fillMaxSize()) {
        Text("La tua libreria", color = Palette.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(24.dp, 24.dp, 24.dp, 8.dp))
        Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
            listOf(LibraryFilter.ALL to "Tutto", LibraryFilter.PLAYLISTS to "Playlist", LibraryFilter.ARTISTS to "Artisti", LibraryFilter.ALBUMS to "Album")
                .forEach { (f, label) ->
                    Pill(label, filter == f) { filter = f }
                    Spacer(Modifier.width(8.dp))
                }
        }
        val load = rememberLoad(filter) { actions.api.library.items(filter, LibrarySort.RECENTS, null, 0, 100) }
        LoadView(load) { page ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(page.items) { item ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                            .clickable { actions.open(item.uri, item.kind, item.name, item.images.best(300)?.url, scope) }
                            .padding(horizontal = 24.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Cover(item.images.best(96)?.url, 52.dp, round = item.kind == MediaKind.ARTIST)
                        Column(Modifier.padding(start = 14.dp)) {
                            Text(item.name, color = Palette.Text, fontSize = 15.sp, maxLines = 1)
                            item.subtitle?.let { Text(it, color = Palette.Muted, fontSize = 13.sp, maxLines = 1) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DetailScreen(actions: Actions, screen: Screen.Detail) {
    val scope = rememberCoroutineScope()
    val state = actions.player.state.collectAsState().value
    val load = rememberLoad(screen.uri) {
        val api = actions.api
        when (screen.kind) {
            MediaKind.PLAYLIST -> api.playlists.tracks(screen.uri, 0, 100).items
            MediaKind.ALBUM -> api.catalog.albumTracks(screen.uri, 0, 100).items
            MediaKind.ARTIST -> api.catalog.artistTopTracks(screen.uri)
            else -> api.library.likedTracks(0, 100).items.map { it.track }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(24.dp), verticalAlignment = Alignment.Bottom) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(Palette.Raised2).clickable { actions.back() },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Indietro", tint = Palette.Text) }
            Spacer(Modifier.width(20.dp))
            Cover(screen.image, 140.dp, round = screen.kind == MediaKind.ARTIST)
            Column(Modifier.padding(start = 20.dp).weight(1f)) {
                Text(screen.title, color = Palette.Text, fontSize = 32.sp, fontWeight = FontWeight.Bold, maxLines = 2)
            }
            Box(
                Modifier.size(56.dp).clip(CircleShape).background(Palette.Accent).clickable { actions.player.playContext(screen.uri) },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.PlayArrow, "Riproduci", tint = Color.White, modifier = Modifier.size(32.dp)) }
        }
        LoadView(load) { tracks ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(tracks.size) { i ->
                    val t = tracks[i]
                    TrackRow(t, i, state?.item?.uri == t.uri) { actions.player.playContext(screen.uri, t.uri) }
                }
            }
        }
    }
}
