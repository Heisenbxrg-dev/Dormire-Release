package com.music.spotui.ui.components

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.myspoti.engine.R
import com.music.spotui.data.local.LocalShare
import com.music.spotui.data.local.LocalTrack
import com.music.spotui.ui.theme.AppAccent
import com.music.spotui.ui.theme.AppMuted
import com.music.spotui.ui.theme.AppText
import com.music.spotui.ui.theme.tone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** A ZIP of phone files being made for the share sheet: [start] it, show [ZipShareDialog] while it runs. */
class ZipShareState(private val context: android.content.Context, private val scope: CoroutineScope) {
    var running by mutableStateOf(false); private set
    var done by mutableIntStateOf(0); private set
    var total by mutableIntStateOf(0); private set
    private var job: Job? = null

    fun start(name: String, tracks: List<LocalTrack>, numbered: Boolean, keepFolders: Boolean) {
        if (running || tracks.isEmpty()) return
        running = true; done = 0; total = tracks.size
        job = scope.launch {
            val file = try {
                LocalShare.zip(context, name, tracks, numbered, keepFolders) { done = it }
            } finally {
                running = false
            }
            if (file == null) Toast.makeText(context, context.getString(R.string.local_zip_failed), Toast.LENGTH_LONG).show()
            else LocalShare.send(context, file, context.getString(R.string.local_share_zip))
        }
    }

    fun cancel() { job?.cancel() }
}

@Composable
fun rememberZipShare(): ZipShareState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember { ZipShareState(context, scope) }
}

@Composable
fun ZipShareDialog(state: ZipShareState) {
    if (!state.running) return
    AlertDialog(
        onDismissRequest = {},
        containerColor = tone(0xFF282828),
        title = { Text(stringResource(R.string.local_share_zip), color = AppText) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.local_zip_progress, state.done, state.total), color = AppMuted)
                LinearProgressIndicator(
                    progress = { if (state.total == 0) 0f else state.done.toFloat() / state.total },
                    color = AppAccent, modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = { state.cancel() }) { Text(stringResource(R.string.add_to_playlist_button_cancel), color = AppText) }
        },
    )
}
