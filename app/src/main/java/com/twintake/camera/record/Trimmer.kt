package com.twintake.camera.record

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.twintake.camera.domain.TrimPlan
import java.nio.ByteBuffer

/**
 * Lossless trim: copies samples between the requested range (start snaps to the previous sync
 * frame) into a new MP4 with rebased timestamps. No re-encode, so it's fast and quality-preserving.
 */
object Trimmer {

    fun trim(inputPath: String, outputPath: String, startUs: Long, endUs: Long): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(inputPath)
            copy(extractor, outputPath, startUs, endUs)
        } catch (e: Exception) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }

    fun trim(context: Context, uri: Uri, outputPath: String, startUs: Long, endUs: Long): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            copy(extractor, outputPath, startUs, endUs)
        } catch (e: Exception) {
            false
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun copy(extractor: MediaExtractor, outputPath: String, startUs: Long, endUs: Long): Boolean {
        var muxer: MediaMuxer? = null
        try {
            val durationUs = trackDurationUs(extractor)
            val range = TrimPlan.normalize(startUs, endUs, durationUs)
            muxer = MediaMuxer(outputPath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val trackMap = HashMap<Int, Int>()
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    trackMap[i] = muxer.addTrack(format)
                    extractor.selectTrack(i)
                }
            }
            if (trackMap.isEmpty()) return false
            muxer.start()
            extractor.seekTo(range.startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val buffer = ByteBuffer.allocate(1024 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                val track = extractor.sampleTrackIndex
                if (track < 0) break
                val pts = extractor.sampleTime
                if (pts >= range.endUs) break
                val outTrack = trackMap[track]
                if (outTrack != null && TrimPlan.includeSample(pts, range)) {
                    buffer.clear()
                    val size = extractor.readSampleData(buffer, 0)
                    if (size > 0) {
                        info.offset = 0
                        info.size = size
                        info.presentationTimeUs = TrimPlan.rebasePts(pts, range)
                        info.flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0)
                            MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                        muxer.writeSampleData(outTrack, buffer, info)
                    }
                }
                if (!extractor.advance()) break
            }
            muxer.stop()
            return true
        } catch (e: Exception) {
            return false
        } finally {
            runCatching { muxer?.release() }
        }
    }

    private fun trackDurationUs(extractor: MediaExtractor): Long {
        var max = 0L
        for (i in 0 until extractor.trackCount) {
            val f = extractor.getTrackFormat(i)
            if (f.containsKey(MediaFormat.KEY_DURATION)) max = maxOf(max, f.getLong(MediaFormat.KEY_DURATION))
        }
        return max
    }
}
