package com.music.spotui.data.local

import android.content.Context
import android.content.Intent
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

/**
 * Local Files out of the app: a folder of songs as one ZIP, handed to the share sheet (to copy to a USB
 * drive for a console, send to a computer...). The audio is not recompressed (it already is), so it is
 * quick; the file lives in cache/shared/music and is replaced by the next one.
 */
object LocalShare {
    private val unsafe = Regex("[^\\p{L}\\p{N} ._-]")

    /**
     * Zips [tracks] into `<name>.zip`, inside a folder of the same name. [numbered]: "01 Title.mp3"… in the
     * list's order (a playlist); [keepFolders]: each song under its folder on the phone. [onProgress]: songs done.
     * Null when it failed (no space, a file that went away); a cancelled one leaves nothing behind.
     */
    suspend fun zip(
        context: Context, name: String, tracks: List<LocalTrack>,
        numbered: Boolean, keepFolders: Boolean, onProgress: (Int) -> Unit,
    ): File? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "shared/music").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val safe = clean(name).ifBlank { "Music" }
        val out = File(dir, "$safe.zip")
        val tmp = File(dir, "$safe.zip.part")
        val used = HashSet<String>()
        try {
            ZipOutputStream(BufferedOutputStream(tmp.outputStream(), 256 * 1024)).use { zip ->
                zip.setLevel(Deflater.NO_COMPRESSION)
                tracks.forEachIndexed { i, t ->
                    coroutineContext.ensureActive()
                    val input = context.contentResolver.openInputStream(t.uri)
                    if (input != null) input.use {
                        val file = fileName(context, t)
                        val base = (if (numbered) "%02d ".format(i + 1) else "") + file
                        val folder = if (keepFolders) t.folder.trim('/').split('/').filter { it.isNotBlank() }.joinToString("/") { clean(it) } else ""
                        val entry = unique(used, "$safe/" + (if (folder.isNotEmpty()) "$folder/" else "") + base)
                        zip.putNextEntry(ZipEntry(entry))
                        it.copyTo(zip, 128 * 1024)
                        zip.closeEntry()
                    }
                    onProgress(i + 1)
                }
            }
            if (out.exists()) out.delete()
            if (tmp.renameTo(out)) out else { tmp.delete(); null }
        } catch (e: CancellationException) {
            tmp.delete(); throw e
        } catch (e: Exception) {
            app.myspoti.host.android.Logbook.log("local share: zip failed (${e.javaClass.simpleName}: ${e.message?.take(80)})")
            tmp.delete(); null
        }
    }

    fun send(context: Context, file: File, title: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, title).apply {
            if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    private fun clean(s: String) = unsafe.replace(s, "").trim().trim('.')

    /** The file's own name (with its extension) as the phone keeps it; the title and ".mp3" when it does not say. */
    private fun fileName(context: Context, t: LocalTrack): String {
        val shown = runCatching {
            context.contentResolver.query(t.uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return clean(shown ?: "").takeIf { it.contains('.') } ?: (clean(t.title).ifBlank { "track" } + ".mp3")
    }

    /** [path], or the same with " (2)", " (3)"… before the extension when it is taken. */
    private fun unique(used: MutableSet<String>, path: String): String {
        if (used.add(path)) return path
        val dot = path.lastIndexOf('.').takeIf { it > path.lastIndexOf('/') } ?: path.length
        var n = 2
        while (true) {
            val candidate = path.substring(0, dot) + " ($n)" + path.substring(dot)
            if (used.add(candidate)) return candidate
            n++
        }
    }
}
