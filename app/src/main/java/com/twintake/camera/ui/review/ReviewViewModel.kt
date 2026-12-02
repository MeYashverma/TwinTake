package com.twintake.camera.ui.review

import android.app.Application
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.twintake.camera.TwinTakeApp
import com.twintake.camera.domain.FileNaming
import com.twintake.camera.domain.TrimPlan
import com.twintake.camera.record.Trimmer
import com.twintake.camera.ui.camera.MediaRef
import com.twintake.camera.ui.camera.ReviewPayload
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class ReviewUiState(
    val ready: Boolean = false,
    val playing: Boolean = false,
    val positionUs: Long = 0,
    val durationUs: Long = 1,
    val trimStartUs: Long = 0,
    val trimEndUs: Long = 1,
    val hasLandscape: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
)

/** Side-by-side playback of both takes with a synced scrubber and lossless trim + export. */
class ReviewViewModel(app: Application) : AndroidViewModel(app) {

    private val takesRepo = (app as TwinTakeApp).container.takes
    private val _state = MutableStateFlow(ReviewUiState())
    val state: StateFlow<ReviewUiState> = _state.asStateFlow()

    private var portrait: MediaPlayer? = null
    private var landscape: MediaPlayer? = null
    private var payload: ReviewPayload? = null
    private var loadedKey: String? = null
    private var ticker: Job? = null
    private var portraitSurface: Surface? = null
    private var landscapeSurface: Surface? = null

    fun load(p: ReviewPayload) {
        val key = (p.portrait.uri ?: p.portrait.path) + "|" + (p.landscape?.uri ?: p.landscape?.path)
        if (key == loadedKey) return
        loadedKey = key
        payload = p
        releasePlayers()
        portrait = createPlayer(p.portrait) { mp ->
            val dur = mp.duration.toLong() * 1000
            _state.update { it.copy(ready = true, durationUs = dur.coerceAtLeast(1), trimEndUs = dur.coerceAtLeast(1), hasLandscape = p.landscape != null) }
            portraitSurface?.let { mp.setSurface(it) }
            startTicker()
        }
        if (p.landscape != null) {
            // Only ONE audible stream: the secondary (landscape/front) player is muted. Both files carry
            // the same scene audio, so playing both produced overlapping/duplicate sound (P4).
            landscape = createPlayer(p.landscape, muted = true) { mp -> landscapeSurface?.let { mp.setSurface(it) } }
        }
    }

    private fun createPlayer(ref: MediaRef, muted: Boolean = false, onReady: (MediaPlayer) -> Unit): MediaPlayer? {
        return try {
            MediaPlayer().apply {
                if (ref.uri != null) setDataSource(getApplication(), Uri.parse(ref.uri))
                else if (ref.path != null) setDataSource(ref.path)
                isLooping = true
                if (muted) setVolume(0f, 0f)
                setOnPreparedListener { onReady(it) }
                setOnErrorListener { _, _, _ -> _state.update { it.copy(message = "Couldn't play this take") }; true }
                prepareAsync()
            }
        } catch (e: Exception) {
            _state.update { it.copy(message = "Couldn't open recording") }
            null
        }
    }

    fun attachPortraitSurface(surface: Surface?) {
        portraitSurface = surface
        portrait?.setSurface(surface)
    }

    fun attachLandscapeSurface(surface: Surface?) {
        landscapeSurface = surface
        landscape?.setSurface(surface)
    }

    fun togglePlay() {
        val s = _state.value
        if (!s.ready) return
        if (s.playing) { portrait?.pause(); landscape?.pause() }
        else { portrait?.start(); landscape?.start() }
        _state.update { it.copy(playing = !s.playing) }
    }

    fun seekTo(us: Long) {
        val ms = (us / 1000).toInt()
        portrait?.seekTo(ms)
        landscape?.seekTo(ms)
        _state.update { it.copy(positionUs = us) }
    }

    fun setTrim(startUs: Long, endUs: Long) {
        val r = TrimPlan.normalize(startUs, endUs, _state.value.durationUs)
        _state.update { it.copy(trimStartUs = r.startUs, trimEndUs = r.endUs) }
    }

    private fun startTicker() {
        ticker?.cancel()
        ticker = viewModelScope.launch {
            while (true) {
                val pos = (portrait?.currentPosition ?: 0).toLong() * 1000
                _state.update { it.copy(positionUs = pos) }
                delay(100)
            }
        }
    }

    /** Trim both takes to the selected range and export the results to the gallery. */
    fun trimAndSave() {
        val p = payload ?: return
        val s = _state.value
        if (s.busy) return
        _state.update { it.copy(busy = true, message = null) }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                val dir = File(getApplication<Application>().cacheDir, "trim").apply { mkdirs() }
                val results = mutableListOf<Boolean>()
                for (ref in listOfNotNull(p.portrait, p.landscape)) {
                    val baseName = (ref.path?.let { File(it).name } ?: ref.uri?.let { Uri.parse(it).lastPathSegment } ?: "take.mp4")
                    val out = File(dir, FileNaming.trimmedFileName(baseName))
                    val trimmed = if (ref.uri != null)
                        Trimmer.trim(getApplication(), Uri.parse(ref.uri), out.absolutePath, s.trimStartUs, s.trimEndUs)
                    else if (ref.path != null)
                        Trimmer.trim(ref.path, out.absolutePath, s.trimStartUs, s.trimEndUs)
                    else false
                    if (trimmed) {
                        val uri = takesRepo.exportToGallery(out.absolutePath, p.project)
                        results.add(uri != null)
                    } else results.add(false)
                }
                results.all { it }
            }
            _state.update {
                it.copy(busy = false, message = if (ok) "Saved trimmed takes to Gallery" else "Trim failed — try a wider range")
            }
        }
    }

    /** One-tap export of the original (untrimmed) takes to the gallery. */
    fun exportOriginals() {
        val p = payload ?: return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                listOfNotNull(p.portrait, p.landscape).all { ref ->
                    if (ref.uri != null) true // already in gallery
                    else ref.path != null && takesRepo.exportToGallery(ref.path, p.project) != null
                }
            }
            _state.update { it.copy(busy = false, message = if (ok) "Saved to Gallery" else "Export failed") }
        }
    }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    private fun releasePlayers() {
        runCatching { portrait?.release() }; portrait = null
        runCatching { landscape?.release() }; landscape = null
    }

    /** Pause without tearing down (app backgrounded). */
    fun pausePlayback() {
        runCatching { portrait?.pause() }
        runCatching { landscape?.pause() }
        _state.update { it.copy(playing = false) }
    }

    /**
     * Fully stop + release playback when leaving the review screen (P2). Without this the players kept
     * playing in the background after returning to the camera (battery/audio-focus/resource leak).
     * Resets loadedKey so reopening the same take reloads cleanly.
     */
    fun stopAndRelease() {
        ticker?.cancel(); ticker = null
        runCatching { portrait?.pause() }
        runCatching { landscape?.pause() }
        releasePlayers()
        portraitSurface = null; landscapeSurface = null
        loadedKey = null
        _state.update { it.copy(playing = false, ready = false, positionUs = 0) }
    }

    override fun onCleared() {
        ticker?.cancel()
        releasePlayers()
        super.onCleared()
    }
}
