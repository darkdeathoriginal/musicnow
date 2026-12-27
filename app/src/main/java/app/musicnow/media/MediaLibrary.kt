package app.musicnow.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException

/** Puts finished files where music players and the gallery find them. */
class MediaLibrary(context: Context) {
    private val resolver = context.contentResolver

    fun save(file: File, title: String, extension: String, mime: String): Uri {
        val video = mime.startsWith("video/")
        val collection =
            if (video) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val folder = if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_MUSIC
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "${safeName(title)}.$extension")
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/MusicNow")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("could not create the file")
        try {
            resolver.openOutputStream(uri).use { out ->
                file.inputStream().use { it.copyTo(out ?: throw IOException("could not open the file")) }
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    /** False when the file was already gone. */
    fun delete(uri: Uri): Boolean = runCatching { resolver.delete(uri, null, null) > 0 }.getOrDefault(false)

    private fun safeName(title: String) =
        title.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]+"""), "_").trim(' ', '.').take(100).ifBlank { "download" }
}
