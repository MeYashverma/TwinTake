package com.twintake.camera.ui.photo

import android.app.Application
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.twintake.camera.TwinTakeApp
import com.twintake.camera.domain.PhotoMetadata
import com.twintake.camera.photo.PhotoFileRef
import com.twintake.camera.photo.PhotoMetadataReader
import com.twintake.camera.ui.camera.PhotoReviewPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

data class PhotoReviewUiState(
    val portrait: ImageBitmap? = null,
    val landscape: ImageBitmap? = null,
    val portraitMeta: PhotoMetadata? = null,
    val landscapeMeta: PhotoMetadata? = null,
    val showingPortrait: Boolean = true,
    val compare: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
    val deleted: Boolean = false,
)

/** Loads the P+L crops of one take, reads REAL metadata, and offers delete/share/export. */
class PhotoReviewViewModel(app: Application) : AndroidViewModel(app) {

    private val photos = (app as TwinTakeApp).container.photos
    private val _state = MutableStateFlow(PhotoReviewUiState())
    val state: StateFlow<PhotoReviewUiState> = _state.asStateFlow()

    private var payload: PhotoReviewPayload? = null
    private var loadedKey: String? = null

    fun load(p: PhotoReviewPayload) {
        val key = (p.portrait?.uri ?: p.portrait?.path) + "|" + (p.landscape?.uri ?: p.landscape?.path)
        if (key == loadedKey) return
        loadedKey = key
        payload = p
        _state.update { PhotoReviewUiState(showingPortrait = p.portrait != null) }
        viewModelScope.launch {
            val (pb, pm) = withContext(Dispatchers.IO) { decode(p.portrait) }
            val (lb, lm) = withContext(Dispatchers.IO) { decode(p.landscape) }
            _state.update { it.copy(portrait = pb, portraitMeta = pm, landscape = lb, landscapeMeta = lm) }
        }
    }

    private fun decode(ref: PhotoFileRef?): Pair<ImageBitmap?, PhotoMetadata?> {
        if (ref == null) return null to null
        val ctx = getApplication<Application>()
        val bmp = runCatching {
            // Cap the longest side so a full-res photo doesn't blow memory, while leaving room to zoom.
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream(ref)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            val longest = max(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (longest / sample > 2560) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            openStream(ref)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }.getOrNull()
        val meta = PhotoMetadataReader.read(ctx, ref.uri, ref.path, ref.widthPx, ref.heightPx, ref.sizeBytes, if (ref.portrait) "Portrait crop" else "Landscape crop")
        return bmp?.asImageBitmap() to meta
    }

    private fun openStream(ref: PhotoFileRef) =
        if (ref.uri != null) getApplication<Application>().contentResolver.openInputStream(Uri.parse(ref.uri))
        else ref.path?.let { java.io.File(it).inputStream() }

    fun showPortrait() = _state.update { it.copy(showingPortrait = true) }
    fun showLandscape() = _state.update { it.copy(showingPortrait = false) }
    fun toggleCompare() = _state.update { it.copy(compare = !it.compare) }
    fun dismissMessage() = _state.update { it.copy(message = null) }

    private fun currentRef(): PhotoFileRef? {
        val p = payload ?: return null
        return if (_state.value.showingPortrait) p.portrait ?: p.landscape else p.landscape ?: p.portrait
    }

    fun deleteCurrent() {
        val ref = currentRef() ?: return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { photos.delete(ref.uri, ref.path) }
            _state.update { it.copy(message = if (ok) "Photo deleted" else "Couldn't delete", deleted = ok) }
        }
    }

    fun exportCurrent() {
        val ref = currentRef() ?: return
        if (ref.uri != null) { _state.update { it.copy(message = "Already in Gallery") }; return }
        val path = ref.path ?: return
        viewModelScope.launch {
            _state.update { it.copy(busy = true) }
            val uri = withContext(Dispatchers.IO) { photos.exportToGallery(path, payload?.project ?: "TwinTake") }
            _state.update { it.copy(busy = false, message = if (uri != null) "Saved to Gallery" else "Export failed") }
        }
    }

    fun shareCurrent() {
        val ref = currentRef() ?: return
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) {
                if (ref.uri != null) Uri.parse(ref.uri)
                else ref.path?.let { photos.exportToGallery(it, payload?.project ?: "TwinTake") }
            }
            if (uri == null) { _state.update { it.copy(message = "Couldn't share") }; return@launch }
            val mime = if (ref.name.endsWith(".heic")) "image/heic" else "image/jpeg"
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { ctx.startActivity(Intent.createChooser(intent, "Share photo").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                .onFailure { _state.update { it.copy(message = "Couldn't share") } }
        }
    }

    fun reset() {
        loadedKey = null
        payload = null
        _state.update { PhotoReviewUiState() }
    }
}
