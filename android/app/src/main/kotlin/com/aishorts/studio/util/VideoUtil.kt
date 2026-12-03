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

  fun concatMp4Files(firstFile: File, secondFile: File, outFile: File): Double =
    concatMp4Files(listOf(firstFile, secondFile), outFile)

  fun concatMp4Files(inputs: List<File>, outFile: File): Double {
    require(inputs.isNotEmpty()) { "At least one MP4 file is required for concatenation." }
    outFile.parentFile?.mkdirs()
    if (inputs.size == 1) {
      inputs.first().copyTo(outFile, overwrite = true)
      return measureDurationSeconds(outFile)
    }

    val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    var started = false
    val sharedBuffer = ByteBuffer.allocate(1024 * 1024)
    val info = MediaCodec.BufferInfo()

    try {
      val firstEx = MediaExtractor()
      val outV: Int
      val outA: Int
      try {
        firstEx.setDataSource(inputs.first().absolutePath)
        val v1 = findTrack(firstEx, "video/")
        val a1 = findTrack(firstEx, "audio/")
        outV = if (v1 >= 0) muxer.addTrack(firstEx.getTrackFormat(v1)) else -1
        outA = if (a1 >= 0) muxer.addTrack(firstEx.getTrackFormat(a1)) else -1
      } finally {
        firstEx.release()
      }

      muxer.start()
      started = true

      var offsetUs = 0L
      for (file in inputs) {
        val extractor = MediaExtractor()
        try {
          extractor.setDataSource(file.absolutePath)
          val vTrack = findTrack(extractor, "video/")
          val aTrack = findTrack(extractor, "audio/")
          var chapterMaxEndUs = offsetUs

          if (vTrack >= 0 && outV >= 0) {
            extractor.selectTrack(vTrack)
            chapterMaxEndUs =
              max(chapterMaxEndUs, copyTrackSamples(extractor, muxer, outV, offsetUs, sharedBuffer, info))
            extractor.unselectTrack(vTrack)
          }
          if (aTrack >= 0 && outA >= 0) {
            extractor.selectTrack(aTrack)
            chapterMaxEndUs =
              max(chapterMaxEndUs, copyTrackSamples(extractor, muxer, outA, offsetUs, sharedBuffer, info))
            extractor.unselectTrack(aTrack)
          }
          offsetUs = chapterMaxEndUs + 33_333L
        } finally {
          extractor.release()
        }
      }
    } finally {
      if (started) runCatching { muxer.stop() }
      runCatching { muxer.release() }
    }
    return measureDurationSeconds(outFile)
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
    buffer: ByteBuffer,
    info: MediaCodec.BufferInfo,
  ): Long {
    var lastPtsUs = ptsOffsetUs
    while (true) {
      buffer.clear()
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
    return lastPtsUs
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
