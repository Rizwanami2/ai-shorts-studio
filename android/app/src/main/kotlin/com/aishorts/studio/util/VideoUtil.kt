package com.aishorts.studio.util

import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.roundToLong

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
      val sampleFlags = extractor.sampleFlags
      var codecFlags = 0
      if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
        codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
      }
      if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
        codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
      }
      info.flags = codecFlags
      lastPtsUs = max(lastPtsUs, info.presentationTimeUs)
      muxer.writeSampleData(outTrack, buffer, info)
      extractor.advance()
    }
    return lastPtsUs
  }

  data class VideoInspection(
    val durationSeconds: Double,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val aspectRatio: String,
  )

  fun detectAspectRatioLabel(width: Int, height: Int, rotationDeg: Int = 0): String {
    if (width <= 0 || height <= 0) return "9:16"
    val rotated = ((rotationDeg % 180) + 180) % 180 == 90
    val displayW = if (rotated) height else width
    val displayH = if (rotated) width else height
    return if (displayW > displayH) "16:9" else "9:16"
  }

  fun inspectVideoMetadata(mp4File: File): VideoInspection {
    val retriever = MediaMetadataRetriever()
    return try {
      retriever.setDataSource(mp4File.absolutePath)
      val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
      val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
      val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
      val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
      VideoInspection(
        durationSeconds = round(ms / 10.0) / 100.0,
        width = w,
        height = h,
        rotationDegrees = rot,
        aspectRatio = detectAspectRatioLabel(w, h, rot),
      )
    } catch (_: Exception) {
      VideoInspection(0.0, 0, 0, 0, "9:16")
    } finally {
      retriever.release()
    }
  }

  fun measureDurationSeconds(mp4File: File): Double = inspectVideoMetadata(mp4File).durationSeconds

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

  internal data class PcmWave(
    val sampleRate: Int,
    val channels: Int,
    val samples: ShortArray,
  )

  internal fun parseWavBytes(wav: ByteArray): PcmWave? {
    if (wav.size < 44) return null
    val bb = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
    if (String(wav, 0, 4) != "RIFF" || String(wav, 8, 4) != "WAVE") return null
    var offset = 12
    var sampleRate = 24000
    var channels = 1
    var bitsPerSample = 16
    var pcmOffset = -1
    var pcmSize = 0
    while (offset + 8 <= wav.size) {
      val chunkId = String(wav, offset, 4)
      val chunkSize = bb.getInt(offset + 4).coerceAtLeast(0)
      val bodyStart = offset + 8
      if (chunkId == "fmt " && bodyStart + 16 <= wav.size) {
        channels = bb.getShort(bodyStart + 2).toInt().coerceIn(1, 2)
        sampleRate = bb.getInt(bodyStart + 4).coerceIn(8000, 96000)
        bitsPerSample = bb.getShort(bodyStart + 14).toInt()
      } else if (chunkId == "data") {
        pcmOffset = bodyStart
        pcmSize = min(chunkSize, wav.size - bodyStart)
        break
      }
      offset = bodyStart + chunkSize + (chunkSize and 1)
    }
    if (pcmOffset < 0 || pcmSize < 2 || bitsPerSample != 16) return null
    val sampleCount = pcmSize / 2
    val shorts = ShortArray(sampleCount)
    bb.position(pcmOffset)
    bb.asShortBuffer().get(shorts)
    return PcmWave(sampleRate = sampleRate, channels = channels, samples = shorts)
  }

  internal fun resampleToMono(
    samples: ShortArray,
    srcChannels: Int,
    srcRate: Int,
    dstRate: Int = 44100,
  ): ShortArray {
    if (samples.isEmpty() || srcChannels <= 0 || srcRate <= 0) return ShortArray(0)
    val mono =
      if (srcChannels == 1) {
        samples
      } else {
        val frames = samples.size / srcChannels
        ShortArray(frames) { idx ->
          var acc = 0
          for (ch in 0 until srcChannels) acc += samples[idx * srcChannels + ch]
          (acc / srcChannels).toShort()
        }
      }
    if (srcRate == dstRate || mono.isEmpty()) return mono
    val outLen = max(1, ((mono.size.toLong() * dstRate) / srcRate).toInt())
    val ratio = mono.size.toDouble() / outLen
    return ShortArray(outLen) { i ->
      val pos = i * ratio
      val idx = pos.toInt().coerceIn(0, mono.lastIndex)
      val nextIdx = min(idx + 1, mono.lastIndex)
      val frac = pos - idx
      ((mono[idx] * (1.0 - frac)) + (mono[nextIdx] * frac)).roundToInt().coerceIn(-32768, 32767).toShort()
    }
  }

  internal fun mixPcmTracks(
    voice: ShortArray,
    bed: ShortArray,
    maxSamples: Int,
    bedGain: Float = 0.25f,
  ): ShortArray {
    val len = maxSamples.coerceAtLeast(1)
    val clippedVoice = voice.size > len
    val fadeLen = if (clippedVoice) min(660, len) else 0
    return ShortArray(len) { i ->
      val rawV = if (i < voice.size) voice[i].toFloat() else 0f
      val env =
        if (fadeLen > 0 && i >= len - fadeLen) {
          ((len - 1 - i).coerceAtLeast(0).toFloat() / fadeLen.toFloat())
        } else 1f
      val b = if (i < bed.size) (bed[i] * bedGain) else 0f
      (rawV * env + b).roundToInt().coerceIn(-32768, 32767).toShort()
    }
  }

  /**
   * Keeps H.264 video frames untouched while mixing a locked Gemini TTS WAV voiceover cleanly over
   * an attenuated copy of Omni's SFX/ambient audio bed, encoding to uniform 44.1kHz mono AAC.
   */
  fun mixWavAudioIntoMp4(
    sourceMp4: File,
    wavBytes: ByteArray,
    outMp4: File,
  ): Boolean {
    val parsedWav = parseWavBytes(wavBytes) ?: return false
    val targetRate = 44100
    val voiceMono = resampleToMono(parsedWav.samples, parsedWav.channels, parsedWav.sampleRate, targetRate)
    if (voiceMono.isEmpty()) return false

    val videoDurUs = (measureDurationSeconds(sourceMp4) * 1_000_000.0).roundToLong().coerceAtLeast(1_000_000L)
    val bedPcm = decodeMp4AudioToMono44100(sourceMp4, targetRate)
    val maxSamples = ((videoDurUs * targetRate) / 1_000_000L).toInt().coerceAtLeast(targetRate)
    val mixed = mixPcmTracks(voiceMono, bedPcm, maxSamples, bedGain = 0.25f)

    outMp4.parentFile?.mkdirs()
    val encFormat =
      MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, targetRate, 1).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
      }

    var encoder: MediaCodec? = null
    var muxer: MediaMuxer? = null
    var videoExtractor: MediaExtractor? = null
    var muxerStarted = false

    return try {
      val aacFrames = mutableListOf<Pair<ByteArray, MediaCodec.BufferInfo>>()
      val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
      encoder = enc
      enc.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
      enc.start()

      var outAudioFormat: MediaFormat? = null
      var inputIdxSample = 0
      var eosSent = false
      var encDone = false
      val encInfo = MediaCodec.BufferInfo()

      while (!encDone) {
        if (!eosSent) {
          val inIndex = enc.dequeueInputBuffer(5000L)
          if (inIndex >= 0) {
            val inBuf = enc.getInputBuffer(inIndex)!!
            inBuf.clear()
            if (inputIdxSample >= mixed.size) {
              enc.queueInputBuffer(inIndex, 0, 0, (inputIdxSample * 1_000_000L) / targetRate, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
              eosSent = true
            } else {
              val chunkSamples = min(inBuf.capacity() / 2, mixed.size - inputIdxSample)
              val bb = ByteBuffer.allocate(chunkSamples * 2).order(ByteOrder.LITTLE_ENDIAN)
              for (k in 0 until chunkSamples) bb.putShort(mixed[inputIdxSample + k])
              inBuf.put(bb.array())
              val ptsUs = (inputIdxSample * 1_000_000L) / targetRate
              enc.queueInputBuffer(inIndex, 0, chunkSamples * 2, ptsUs, 0)
              inputIdxSample += chunkSamples
            }
          }
        }
        val outIndex = enc.dequeueOutputBuffer(encInfo, 5000L)
        when {
          outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> outAudioFormat = enc.outputFormat
          outIndex >= 0 -> {
            val outBuf = enc.getOutputBuffer(outIndex)!!
            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && encInfo.size > 0) {
              val copy = ByteArray(encInfo.size)
              outBuf.position(encInfo.offset)
              outBuf.get(copy)
              val infoCopy = MediaCodec.BufferInfo().apply {
                set(0, encInfo.size, encInfo.presentationTimeUs, encInfo.flags)
              }
              aacFrames.add(copy to infoCopy)
            }
            enc.releaseOutputBuffer(outIndex, false)
            if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) encDone = true
          }
        }
      }

      val audioFmt = outAudioFormat ?: return false
      val exV = MediaExtractor().apply { setDataSource(sourceMp4.absolutePath) }
      videoExtractor = exV
      val vTrack = findTrack(exV, "video/")
      if (vTrack < 0) return false

      val mx = MediaMuxer(outMp4.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
      muxer = mx
      val outV = mx.addTrack(exV.getTrackFormat(vTrack))
      val outA = mx.addTrack(audioFmt)
      mx.start()
      muxerStarted = true

      val sharedBuffer = ByteBuffer.allocate(1024 * 1024)
      val vInfo = MediaCodec.BufferInfo()
      exV.selectTrack(vTrack)
      copyTrackSamples(exV, mx, outV, 0L, sharedBuffer, vInfo)
      exV.unselectTrack(vTrack)

      for ((frameBytes, infoCopy) in aacFrames) {
        mx.writeSampleData(outA, ByteBuffer.wrap(frameBytes), infoCopy)
      }
      outMp4.exists() && outMp4.length() > 1024L
    } catch (_: Exception) {
      outMp4.delete()
      false
    } finally {
      runCatching { encoder?.stop() }
      runCatching { encoder?.release() }
      runCatching { videoExtractor?.release() }
      if (muxerStarted) runCatching { muxer?.stop() }
      runCatching { muxer?.release() }
    }
  }

  private fun decodeMp4AudioToMono44100(mp4File: File, targetRate: Int): ShortArray {
    val ex = MediaExtractor()
    var dec: MediaCodec? = null
    return try {
      ex.setDataSource(mp4File.absolutePath)
      val aTrack = findTrack(ex, "audio/")
      if (aTrack < 0) return ShortArray(0)
      ex.selectTrack(aTrack)
      val fmt = ex.getTrackFormat(aTrack)
      val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return ShortArray(0)
      var srcRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
      var srcChannels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

      val codec = MediaCodec.createDecoderByType(mime)
      dec = codec
      codec.configure(fmt, null, null, 0)
      codec.start()

      val rawOut = ByteArrayOutputStream()
      val info = MediaCodec.BufferInfo()
      var inputDone = false
      var outputDone = false
      while (!outputDone) {
        if (!inputDone) {
          val inIdx = codec.dequeueInputBuffer(5000L)
          if (inIdx >= 0) {
            val buf = codec.getInputBuffer(inIdx)!!
            val sz = ex.readSampleData(buf, 0)
            if (sz < 0) {
              codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
              inputDone = true
            } else {
              codec.queueInputBuffer(inIdx, 0, sz, ex.sampleTime, 0)
              ex.advance()
            }
          }
        }
        val outIdx = codec.dequeueOutputBuffer(info, 5000L)
        when {
          outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
            val of = codec.outputFormat
            if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) srcRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) srcChannels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
          }
          outIdx >= 0 -> {
            val outBuf = codec.getOutputBuffer(outIdx)!!
            if (info.size > 0) {
              val chunk = ByteArray(info.size)
              outBuf.position(info.offset)
              outBuf.get(chunk)
              rawOut.write(chunk)
            }
            codec.releaseOutputBuffer(outIdx, false)
            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
          }
        }
      }
      val bytes = rawOut.toByteArray()
      if (bytes.size < 2) return ShortArray(0)
      val shorts = ShortArray(bytes.size / 2)
      ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
      resampleToMono(shorts, srcChannels, srcRate, targetRate)
    } catch (_: Exception) {
      ShortArray(0)
    } finally {
      runCatching { dec?.stop() }
      runCatching { dec?.release() }
      runCatching { ex.release() }
    }
  }
}
