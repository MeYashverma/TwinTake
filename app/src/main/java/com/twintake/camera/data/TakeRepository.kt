package com.twintake.camera.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import com.twintake.camera.domain.FileNaming
import com.twintake.camera.record.OutputTarget
import java.io.File

/** One recording's destination, kept so we can finalize or discard it after the take. */
data class RecordingHandle(
    val target: OutputTarget,
    val uri: Uri?,
    val path: String?,
    val displayName: String,
    val portrait: Boolean,
)

data class TakeItem(
    val uri: Uri?,
    val path: String?,
    val name: String,
    val sizeBytes: Long,
    val dateMillis: Long,
    val durationMs: Long,
)

/**
 * Scoped-storage take management. With save-to-gallery on we record straight into a pending
 * MediaStore item (finalized on success, deleted on failure); off we record into the app's
 * external Movies dir and export on demand. Orphaned pending items (process death mid-take) are
 * cleaned on launch — MP4 can't finalize after a crash, so this is the honest recovery path.
 */
class TakeRepository(private val context: Context) {

    private val resolver get() = context.contentResolver

    fun createHandle(project: String, takeNumber: Int, portrait: Boolean, saveToGallery: Boolean, withDateTime: Boolean): RecordingHandle {
        val ts = if (withDateTime) FileNaming.timestamp(System.currentTimeMillis()) else null
        val name = FileNaming.takeFileName(project, takeNumber, portrait, ts)
        val safeProject = FileNaming.sanitizeProject(project)
        return if (saveToGallery) {
            val relative = "${Environment.DIRECTORY_MOVIES}/TwinTake/$safeProject"
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, relative)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("MediaStore insert failed")
            val fd: ParcelFileDescriptor = resolver.openFileDescriptor(uri, "rw")
                ?: throw IllegalStateException("Couldn't open recording file")
            RecordingHandle(OutputTarget.Fd(fd), uri, null, name, portrait)
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "TwinTake/$safeProject")
            dir.mkdirs()
            val file = File(dir, name)
            RecordingHandle(OutputTarget.Path(file.absolutePath), null, file.absolutePath, name, portrait)
        }
    }

    fun finalize(handle: RecordingHandle, success: Boolean) {
        if (handle.uri != null) {
            if (success) {
                val values = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                runCatching { resolver.update(handle.uri, values, null, null) }
            } else {
                runCatching { resolver.delete(handle.uri, null, null) }
            }
        } else if (handle.path != null && !success) {
            runCatching { File(handle.path).delete() }
        }
    }

    /** Copy an app-private take into the gallery (used when save-to-gallery is off). */
    fun exportToGallery(path: String, project: String): Uri? {
        val src = File(path)
        if (!src.exists()) return null
        val safeProject = FileNaming.sanitizeProject(project)
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, src.name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/TwinTake/$safeProject")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        runCatching {
            resolver.openOutputStream(uri)?.use { out -> src.inputStream().use { it.copyTo(out) } }
            val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        }.onFailure { runCatching { resolver.delete(uri, null, null) }; return null }
        return uri
    }

    /** Delete pending items left behind by a crashed take (owned by this app). */
    fun cleanupOrphans() {
        val projection = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.OWNER_PACKAGE_NAME)
        runCatching {
            resolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI, projection,
                "${MediaStore.Video.Media.IS_PENDING} = 1", null, null,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val ownerCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.OWNER_PACKAGE_NAME)
                while (cursor.moveToNext()) {
                    if (cursor.getString(ownerCol) == context.packageName) {
                        val uri = Uri.withAppendedPath(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cursor.getLong(idCol).toString())
                        runCatching { resolver.delete(uri, null, null) }
                    }
                }
            }
        }
    }

    /** Free bytes on the volume that holds recordings (for the storage estimate). */
    fun freeBytes(): Long {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
        return dir.freeSpace
    }
}
