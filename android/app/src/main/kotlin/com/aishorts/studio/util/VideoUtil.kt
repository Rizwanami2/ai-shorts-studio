package com.aishorts.studio.util

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.round

object VideoUtil {

  fun concatMp4Files(firstFile: File, secondFile: File, outFile: File): Double {
    outFile.parentFile?.mkdirs()
    val ex1 = MediaExtractor().apply { setDataSource(firstFile.absolutePath) }
    val ex2 = MediaExtractor().apply { setDataSource(secondFile.absolutePath) }
    val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    var started = false
    try {
      val v1 = findTrack(ex1, "video/")
      val a1 = findTrack(ex1, "audio/")
      val v2 = findTrack(ex2, "video/")
      val a2 = findTrack(ex2, "audio/")

      val outV = if (v1 >= 0) muxer.addTrack(ex1.getTrackFormat(v1)) else -1
      val outA = if (a1 >= 0) muxer.addTrack(ex1.getTrackFormat(a1)) else -1
      muxer.start()
      started = true

      var offsetUs = 0L
      if (v1 >= 0 && outV >= 0) {
        ex1.selectTrack(v1)
        offsetUs = max(offsetUs, copyTrackSamples(ex1, muxer, outV, 0L))
        ex1.unselectTrack(v1)
      }
      if (a1 >= 0 && outA >= 0) {
        ex1.selectTrack(a1)
        offsetUs = max(offsetUs, copyTrackSamples(ex1, muxer, outA, 0L))
        ex1.unselectTrack(a1)
      }

      if (v2 >= 0 && outV >= 0) {
        ex2.selectTrack(v2)
        copyTrackSamples(ex2, muxer, outV, offsetUs)
        ex2.unselectTrack(v2)
      }
      if (a2 >= 0 && outA >= 0) {
        ex2.selectTrack(a2)
        copyTrackSamples(ex2, muxer, outA, offsetUs)
        ex2.unselectTrack(a2)
      }
      return measureDurationSeconds(outFile)
    } finally {
      if (started) muxer.stop()
      muxer.release()
      ex1.release()
      ex2.release()
    }
  }

  private fun findTrack(extractor: MediaExtractor, mimePrefix: String): Int {
    for (i in 0 until extractor.trackCount) {
      val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
      if (mime.startsWith(mimePrefix)) return i
    }
    return -1
  }

  private fun copyTrackSamples(
    extractor: MediaExtractor,
    muxer: MediaMuxer,
    outTrack: Int,
    ptsOffsetUs: Long,
  ): Long {
    val buffer = ByteBuffer.allocate(512 * 1024)
    val info = MediaCodec.BufferInfo()
    var lastPtsUs = ptsOffsetUs
    while (true) {
      val size = extractor.readSampleData(buffer, 0)
      if (size < 0) break
      info.offset = 0
      info.size = size
      info.presentationTimeUs = extractor.sampleTime + ptsOffsetUs
      @Suppress("DEPRECATION")
      info.flags = extractor.sampleFlags
      lastPtsUs = max(lastPtsUs, info.presentationTimeUs)
      muxer.writeSampleData(outTrack, buffer, info)
      extractor.advance()
    }
    return lastPtsUs + 33_333L
  }

  fun measureDurationSeconds(mp4File: File): Double {
    val retriever = MediaMetadataRetriever()
    return try {
      retriever.setDataSource(mp4File.absolutePath)
      val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
      round(ms / 10.0) / 100.0
    } catch (_: Exception) {
      0.0
    } finally {
      retriever.release()
    }
  }

  fun extractThumbnail(mp4File: File, outJpgFile: File): Boolean {
    val retriever = MediaMetadataRetriever()
    return try {
      retriever.setDataSource(mp4File.absolutePath)
      val frame = retriever.getFrameAtTime(400_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: return false
      outJpgFile.parentFile?.mkdirs()
      FileOutputStream(outJpgFile).use { out ->
        frame.compress(Bitmap.CompressFormat.JPEG, 85, out)
      }
      frame.recycle()
      outJpgFile.exists()
    } catch (_: Exception) {
      false
    } finally {
      retriever.release()
    }
  }
}
