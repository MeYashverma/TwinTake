package com.twintake.camera.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import com.twintake.camera.domain.FileNaming
import com.twintake.camera.photo.PhotoFileRef
import java.io.File

/**
 * Scoped-storage photo management, mirroring [TakeRepository]. With save-to-gallery on, a photo is
 * copied into a pending MediaStore.Images item (finalized on success, deleted on failure); off, it is
 * written into the app's external Pictures dir and exported on demand. Orphaned pending items (process
 * death mid-save) are cleaned on launch so an interrupted capture never leaves a corrupt/incomplete file.
 */
class PhotoRepository(private val context: Context) {

    private val resolver get() = context.contentResolver

    /**
     * Persist a finished photo file (already EXIF-tagged) into the gallery or app-private storage.
     * Returns a reference with real dimensions + size, or null on failure (pending item removed).
     */
    fun saveFromFile(
        src: File, project: String, displayName: String, mime: String,
        portrait: Boolean, widthPx: Int, heightPx: Int, saveToGallery: Boolean,
    ): PhotoFileRef? {
        if (!src.exists()) return null
        val safeProject = FileNaming.sanitizeProject(project)
        val size = src.length()
        return if (saveToGallery) {
            val relative = "${Environment.DIRECTORY_PICTURES}/TwinTake/$safeProject"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, mime)
                put(MediaStore.Images.Media.RELATIVE_PATH, relative)
                put(MediaStore.Images.Media.WIDTH, widthPx)
                put(MediaStore.Images.Media.HEIGHT, heightPx)
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            val ok = runCatching {
                resolver.openOutputStream(uri)?.use { out -> src.inputStream().use { it.copyTo(out) } }
                    ?: throw IllegalStateException("Couldn't open photo output")
                val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
            }.isSuccess
            if (!ok) { runCatching { resolver.delete(uri, null, null) }; return null }
            PhotoFileRef(uri.toString(), null, displayName, portrait, widthPx, heightPx, size)
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "TwinTake/$safeProject")
            dir.mkdirs()
            val dest = File(dir, displayName)
            val ok = runCatching { src.inputStream().use { input -> dest.outputStream().use { input.copyTo(it) } } }.isSuccess
            if (!ok) { runCatching { dest.delete() }; return null }
            PhotoFileRef(null, dest.absolutePath, displayName, portrait, widthPx, heightPx, size)
        }
    }

    /** Export an app-private photo into the gallery (used when save-to-gallery is off). */
    fun exportToGallery(path: String, project: String): Uri? {
        val src = File(path)
        if (!src.exists()) return null
        val safeProject = FileNaming.sanitizeProject(project)
        val mime = if (src.name.endsWith(".heic")) "image/heic" else "image/jpeg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, src.name)
            put(MediaStore.Images.Media.MIME_TYPE, mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/TwinTake/$safeProject")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        val ok = runCatching {
            resolver.openOutputStream(uri)?.use { out -> src.inputStream().use { it.copyTo(out) } }
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
        }.isSuccess
        if (!ok) { runCatching { resolver.delete(uri, null, null) }; return null }
        return uri
    }

    /** Delete a saved photo by uri or path. */
    fun delete(uri: String?, path: String?): Boolean {
        if (uri != null) return runCatching { resolver.delete(Uri.parse(uri), null, null) > 0 }.getOrDefault(false)
        if (path != null) return runCatching { File(path).delete() }.getOrDefault(false)
        return false
    }

    /** Delete pending image items left behind by a crashed save (owned by this app). */
    fun cleanupOrphans() {
        val projection = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.OWNER_PACKAGE_NAME)
        runCatching {
            resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection,
                "${MediaStore.Images.Media.IS_PENDING} = 1", null, null,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val ownerCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.OWNER_PACKAGE_NAME)
                while (cursor.moveToNext()) {
                    if (cursor.getString(ownerCol) == context.packageName) {
                        val uri = Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cursor.getLong(idCol).toString())
                        runCatching { resolver.delete(uri, null, null) }
                    }
                }
            }
        }
    }

    fun freeBytes(): Long {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir
        return dir.freeSpace
    }
}
