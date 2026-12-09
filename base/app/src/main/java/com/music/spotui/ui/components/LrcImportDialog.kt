package com.music.spotui.ui.components

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.music.spotui.data.api.LyricsApi
import com.music.spotui.data.api.SessionLyrics

/**
 * "Incolla LRC e pubblica": the lyrics of a session edit, written or pasted with their timestamps
 * ("[01:23.45] line"), for any title and length (the song playing fills them in, but they can be
 * changed: one session after the other, without playing them). Kept on the phone and published on LRCLIB,
 * where the next search for that title and length finds them.
 *
 * [onSaved] is called after a save, for the caller to load the lyrics of the song playing again.
 */
@Composable
fun LrcImportDialog(current: LyricsApi.Track?, onClose: () -> Unit, onSaved: () -> Unit) {
    val context = LocalContext.current
    var title by remember { mutableStateOf(current?.title?.let { com.music.spotui.data.api.JuiceWrldLyrics.searchTitle(it) }.orEmpty()) }
    var length by remember {
        mutableStateOf(current?.durationMs?.takeIf { it > 0 }?.let { "%d:%02d".format(it / 60_000, (it / 1000) % 60) }.orEmpty())
    }
    var text by remember { mutableStateOf("") }
    var publish by remember { mutableStateOf(true) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val read = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull()
        if (read.isNullOrBlank()) Toast.makeText(context, "File illeggibile", Toast.LENGTH_SHORT).show() else text = read
    }

    fun save() {
        val name = title.trim()
        val ms = SessionLyrics.parseDuration(length)
        val parsed = SessionLyrics.normalize(text)
        when {
            name.isEmpty() -> Toast.makeText(context, "Scrivi il titolo", Toast.LENGTH_SHORT).show()
            ms <= 0L -> Toast.makeText(context, "Durata non valida (esempio: 15:02)", Toast.LENGTH_SHORT).show()
            parsed == null -> Toast.makeText(context, "Il testo non ha righe con timestamp, come [01:23.45]", Toast.LENGTH_LONG).show()
            else -> {
                val (lrc, plain) = parsed
                val track = LyricsApi.Track("", name, SessionLyrics.LRCLIB_ARTIST, current?.album.orEmpty(), ms)
                if (!SessionLyrics.save(track, lrc)) {
                    Toast.makeText(context, "Impossibile salvare il testo", Toast.LENGTH_LONG).show()
                    return
                }
                if (publish) SessionLyrics.publishLater(track, lrc, plain)
                Toast.makeText(context, if (publish) "Salvato, pubblico su LRCLIB…" else "Testo salvato", Toast.LENGTH_SHORT).show()
                onSaved()
            }
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Incolla LRC e pubblica") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = title, onValueChange = { title = it }, label = { Text("Titolo (come su LRCLIB)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = length, onValueChange = { length = it }, label = { Text("Durata esatta (mm:ss)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    placeholder = { Text("[00:12.30] prima riga\n[00:15.80] seconda riga") },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp), minLines = 8, maxLines = 12,
                )
                TextButton(onClick = { picker.launch(arrayOf("text/*", "application/octet-stream", "*/*")) }) { Text("Importa file .lrc / .txt") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = publish, onCheckedChange = { publish = it })
                    Text("Pubblica su LRCLIB (visibile a tutti)", fontSize = 13.sp)
                }
            }
        },
        confirmButton = { TextButton(onClick = { save() }) { Text("Salva") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Annulla") } },
    )
}
