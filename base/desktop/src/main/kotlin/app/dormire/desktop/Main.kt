package app.dormire.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.unit.DpSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

fun main() = application {
    // The engine's own work runs here, away from the window's thread.
    val engineScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    val session = remember { Session(engineScope).also { it.start() } }
    Window(
        onCloseRequest = { session.close(); exitApplication() },
        title = "Dormire",
        state = rememberWindowState(size = DpSize(1280.dp, 820.dp)),
    ) {
        DormireTheme {
            Box(Modifier.fillMaxSize().background(Palette.Background)) {
                val status by session.status.collectAsState()
                when (val s = status) {
                    is SessionStatus.Ready -> Shell(s.api, s.player)
                    else -> Connecting(s) { session.start() }
                }
            }
        }
    }
}

/** What shows until Spotify is there: progress, the sign-in to do in Chrome, or what went wrong. */
@Composable
private fun Connecting(status: SessionStatus, retry: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
        Text("Dormire", color = Palette.Accent, fontSize = 44.sp, fontWeight = FontWeight.Bold)
        when (status) {
            is SessionStatus.Starting -> {
                Text(status.message, color = Palette.Muted, fontSize = 16.sp, modifier = Modifier.padding(top = 24.dp))
                CircularProgressIndicator(color = Palette.Accent, modifier = Modifier.padding(top = 24.dp))
            }
            SessionStatus.NeedsLogin -> Text(
                "Accedi a Spotify nella finestra di Chrome che si è aperta.\nQuando hai finito, Dormire continua da solo.",
                color = Palette.Text, fontSize = 18.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 24.dp),
            )
            is SessionStatus.Failed -> {
                Text(status.message, color = Palette.Destructive, fontSize = 16.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 24.dp))
                Box(
                    Modifier.padding(top = 24.dp).clip(RoundedCornerShape(24.dp)).background(Palette.Accent).clickable(onClick = retry)
                        .padding(horizontal = 28.dp, vertical = 12.dp),
                ) { Text("Riprova", color = Palette.Text, fontWeight = FontWeight.Bold) }
            }
            is SessionStatus.Ready -> Unit
        }
    }
}

@Composable
private fun Shell(api: app.myspoti.api.MyspotiApi, player: DesktopPlayer) {
    val stack = remember { mutableStateListOf<Screen>(Screen.Home) }
    val actions = remember(api) { Actions(api, player, push = { stack.add(it) }, back = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }) }
    val current = stack.last()
    fun goTo(root: Screen) { stack.clear(); stack.add(root) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.width(240.dp).fillMaxHeight().background(Palette.Panel).padding(12.dp)) {
                Text("Dormire", color = Palette.Accent, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(12.dp, 12.dp, 12.dp, 20.dp))
                NavItem("Home", Icons.Filled.Home, Icons.Outlined.Home, current == Screen.Home) { goTo(Screen.Home) }
                NavItem("Cerca", Icons.Filled.Search, Icons.Outlined.Search, current == Screen.Search) { goTo(Screen.Search) }
                NavItem("Libreria", Icons.Filled.LibraryMusic, Icons.Outlined.LibraryMusic, current == Screen.Library) { goTo(Screen.Library) }
            }
            Box(Modifier.weight(1f).fillMaxHeight().background(Palette.Background)) {
                when (current) {
                    Screen.Home -> HomeScreen(actions)
                    Screen.Search -> SearchScreen(actions)
                    Screen.Library -> LibraryScreen(actions)
                    is Screen.Detail -> DetailScreen(actions, current)
                }
            }
        }
        PlayerBar(player)
    }
}

@Composable
private fun NavItem(label: String, on: ImageVector, off: ImageVector, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (selected) Palette.Raised2 else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (selected) on else off, label, tint = if (selected) Palette.Text else Palette.Muted, modifier = Modifier.size(24.dp))
        Text(label, color = if (selected) Palette.Text else Palette.Muted, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 16.dp))
    }
}
