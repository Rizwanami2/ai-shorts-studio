package com.aishorts.studio.service

import android.content.Context
import android.util.Base64
import com.aishorts.studio.data.AppPreferences
import com.aishorts.studio.data.ChannelRecipes
import com.aishorts.studio.data.LocalShortsStore
import com.aishorts.studio.network.AiTextClient
import com.aishorts.studio.network.GeminiRestClient
import com.aishorts.studio.network.ScenePlan
import com.aishorts.studio.network.ScriptPlan
import com.aishorts.studio.network.VideoItem
import com.aishorts.studio.network.MetaSocialClient
import com.aishorts.studio.network.YouTubeClient
import com.aishorts.studio.util.CoverGenerator
import com.aishorts.studio.util.VideoUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlin.math.roundToInt

data class RenderRequest(
  val topic: String,
  val durationSec: Int,
  val aspectRatio: String,
  val resolution: String,
  val voiceId: String,
  val language: String,
  val style: String,
  val recipeId: String,
  val themeId: String,
  val autoRotateTheme: Boolean,
  val narratedMode: Boolean,
  val useLockedTts: Boolean,
  val autoUploadToYouTube: Boolean,
  val uploadPrivacy: String,
  val customTitle: String = "",
  val customDescription: String = "",
  val customTags: List<String> = emptyList(),
  val existingPlan: ScriptPlan? = null,
)

data class RenderStatusState(
  val isRunning: Boolean = false,
  val isQueueMode: Boolean = false,
  val activeTopic: String = "",
  val progress: Int = 0,
  val statusText: String = "",
  val isError: Boolean = false,
  val completedVideo: VideoItem? = null,
  val latestPlan: ScriptPlan? = null,
  val queueRemaining: Int = 0,
)

object RenderStateBus {
  private val _state = MutableStateFlow(RenderStatusState())
  val state: StateFlow<RenderStatusState> = _state.asStateFlow()

  internal fun update(transform: (RenderStatusState) -> RenderStatusState) {
    _state.value = transform(_state.value)
  }

  fun clearMessage() {
    _state.value = _state.value.copy(statusText = "", isError = false)
  }
}

class VideoRenderEngine(
  private val context: Context,
  private val preferences: AppPreferences = AppPreferences(context),
  private val store: LocalShortsStore = LocalShortsStore(context),
  private val gemini: GeminiRestClient = GeminiRestClient(),
  private val aiText: AiTextClient = AiTextClient(preferences, gemini),
  private val youTubeClient: YouTubeClient = YouTubeClient(preferences),
  private val metaSocialClient: MetaSocialClient = MetaSocialClient(preferences),
) {

  suspend fun renderSingle(
    request: RenderRequest,
    onNotificationProgress: (title: String, detail: String, progress: Int) -> Unit = { _, _, _ -> },
  ): VideoItem {
    val cleanTopic = request.topic.trim()
    require(cleanTopic.isNotEmpty()) { "Topic cannot be empty." }
    val geminiKey = preferences.getGeminiApiKey()
    require(geminiKey.isNotEmpty()) { "Gemini API Key is not set in Settings." }

    val videoId = UUID.randomUUID().toString().replace("-", "").take(12)
    val outFile = store.videoFile(videoId)
    val thumbFile = store.thumbFile(videoId)
    val coverFile = store.coverFile(videoId)

    fun publishStatus(pct: Int, msg: String) {
      RenderStateBus.update {
        it.copy(
          isRunning = true,
          activeTopic = cleanTopic,
          progress = pct,
          statusText = msg,
          isError = false,
        )
      }
      onNotificationProgress(cleanTopic.take(40), msg, pct)
    }

    try {
      publishStatus(6, "Connecting to Gemini cloud...")
      val chapters = GeminiRestClient.computeChapterDurations(request.durationSec)
      val selectedRecipe =
        ChannelRecipes.PRESETS.firstOrNull { it.id == request.recipeId }
          ?: ChannelRecipes.PRESETS.first()
      val baseTheme =
        if (request.autoRotateTheme) {
          ChannelRecipes.VISUAL_THEMES[preferences.peekThemeIndex(ChannelRecipes.VISUAL_THEMES.size)]
        } else {
          ChannelRecipes.VISUAL_THEMES.firstOrNull { it.id == request.themeId }
            ?: ChannelRecipes.VISUAL_THEMES.first()
        }

      val plan: ScriptPlan? =
        if (request.narratedMode) {
          val cached = request.existingPlan
          val cacheMatches =
            cached != null &&
              (cached.target_duration_seconds == request.durationSec ||
                (chapters.size > 1 && cached.scenes.size == chapters.size))
          if (cacheMatches) {
            cached
          } else {
            val profile = AiTextClient.computeDurationScriptProfile(request.durationSec)
            publishStatus(
              if (chapters.size > 1) 10 else 18,
              "Writing ${formatDur(request.durationSec)} YouTube script (~${profile.totalWordBudget}w)...",
            )
            aiText.generateAutoScriptForDuration(
              topic = cleanTopic,
              durationSec = request.durationSec,
              language = request.language,
              style = request.style,
              aspectRatio = request.aspectRatio,
              recipe = selectedRecipe,
              theme = baseTheme,
              onProgress = { msg -> publishStatus(12, msg) },
            )
          }
        } else {
          request.existingPlan
        }

      val chosenTheme =
        if (request.autoRotateTheme) {
          val aiTheme =
            plan?.recommended_theme_id
              ?.trim()
              ?.takeIf { it.isNotEmpty() }
              ?.let { id ->
                ChannelRecipes.VISUAL_THEMES.firstOrNull { it.id.equals(id, ignoreCase = true) }
              }
          aiTheme
            ?: ChannelRecipes.VISUAL_THEMES[
              preferences.getAndAdvanceThemeIndex(ChannelRecipes.VISUAL_THEMES.size)
            ]
        } else {
          baseTheme
        }

      val requestedVoice =
        ChannelRecipes.VOICE_PRESETS.firstOrNull { it.id == request.voiceId }
          ?: ChannelRecipes.VOICE_PRESETS.first()
      val chosenVoice =
        ChannelRecipes.resolveVoicePreset(
          selectedVoice = requestedVoice,
          planRecommendedVoiceId = plan?.recommended_voice_id,
          themeRecommendedVoiceId = chosenTheme.recommendedVoiceId,
        )

      val resultTitle =
        request.customTitle.trim().ifEmpty {
          plan?.title?.takeIf { it.isNotBlank() }
            ?: if (request.aspectRatio == "9:16" && request.durationSec <= 180) "$cleanTopic #Shorts" else cleanTopic
        }
      val resultDesc =
        request.customDescription.trim().ifEmpty {
          plan?.description?.takeIf { it.isNotBlank() } ?: "Explore the story of $cleanTopic."
        }
      val resultTags =
        request.customTags.ifEmpty {
          plan?.hashtags?.takeIf { it.isNotEmpty() }
            ?: if (request.aspectRatio == "9:16" && request.durationSec <= 180) listOf("Shorts", "Mystery", "History")
            else listOf("Mystery", "Documentary", "History")
        }
      val fbCaption = plan?.facebook_caption.orEmpty()
      val pinnedComment = plan?.pinned_comment.orEmpty()
      val istSlot =
        plan?.recommended_ist_slot.orEmpty().ifBlank {
          ChannelRecipes.recommendedIstSlot(request.aspectRatio)
        }

      if (plan != null) {
        RenderStateBus.update { it.copy(latestPlan = plan) }
      }

      var finalInteractionId: String? = null
      val resultMode: String
      val lockTts = request.useLockedTts && request.narratedMode && plan != null

      if (chapters.size == 1) {
        val singleSec = chapters.first()
        val promptToUse =
          if (request.narratedMode && plan != null) {
            GeminiRestClient.buildNarratedOmniPrompt(
              plan = plan,
              language = request.language,
              durationSec = singleSec,
              style = request.style,
              aspectRatio = request.aspectRatio,
              theme = chosenTheme,
              voice = chosenVoice,
              suppressSpokenDialogue = lockTts,
            )
          } else {
            plan?.video_prompt?.takeIf { it.isNotBlank() }
              ?: "Create a ${request.aspectRatio} video about $cleanTopic (${request.style} style, spoken language: ${request.language}). ${chosenTheme.paletteDesc}. ${chosenVoice.promptCue}. Zero screen watermarks."
          }
        resultMode = if (request.narratedMode) "narrated_omni" else "text_to_video"

        val keyframeScene = plan?.scenes?.firstOrNull { it.use_image_to_video }
        val keyframe =
          resolveKeyframe(
            geminiKey = geminiKey,
            aspectRatio = request.aspectRatio,
            scene = keyframeScene,
            cacheFile = null,
            onStatus = { publishStatus(32, it) },
          )

        publishStatus(45, "Rendering ${request.aspectRatio} video (${chosenVoice.label})...")
        val (videoBytes, interactionId) =
          gemini.generateOmniVideo(
            apiKey = geminiKey,
            topic = cleanTopic,
            prompt = promptToUse,
            language = request.language,
            durationSec = singleSec,
            resolution = request.resolution,
            aspectRatio = request.aspectRatio,
            startImageBase64 = keyframe?.first,
            startImageMimeType = keyframe?.second ?: "image/jpeg",
          )
        finalInteractionId = interactionId
        withContext(Dispatchers.IO) { outFile.writeBytes(videoBytes) }

        if (lockTts) {
          val narrationText =
            plan?.scenes?.joinToString(" ") { it.narration.trim() }?.trim().orEmpty()
              .ifBlank { plan?.hook.orEmpty() }
          if (narrationText.isNotEmpty()) {
            applyLockedTtsTrack(
              geminiKey = geminiKey,
              mp4File = outFile,
              narrationText = narrationText,
              voiceName = chosenVoice.geminiTtsVoiceName,
              styleCue = chosenVoice.promptCue,
              onProgress = { publishStatus(78, "Mixing locked ${chosenVoice.label} TTS voiceover...") },
            )
          }
        }
      } else {
        resultMode = if (request.narratedMode) "long_narrated" else "long_omni"
        val jobKey =
          sanitizeKey(cleanTopic, request.durationSec, request.aspectRatio, request.resolution, chosenTheme.id)
        val jobDir = File(context.cacheDir, "long_jobs/$jobKey").apply { mkdirs() }
        val chapterFiles = mutableListOf<File>()

        for ((idx, chSec) in chapters.withIndex()) {
          currentCoroutineContext().ensureActive()
          val chNum = idx + 1
          val chFile = File(jobDir, "ch_${chNum.toString().padStart(2, '0')}.mp4")
          val pct = 16 + (idx * 70) / chapters.size

          if (chFile.exists() && chFile.length() > 1024L) {
            publishStatus(pct, "Resuming: reusing chapter $chNum/${chapters.size}...")
            chapterFiles.add(chFile)
            continue
          }

          val scene = plan?.scenes?.getOrNull(idx)
          val prevScene = if (idx > 0) plan?.scenes?.getOrNull(idx - 1) else null
          val kfCache = File(jobDir, "kf_${chNum.toString().padStart(2, '0')}.bin")
          val keyframe =
            resolveKeyframe(
              geminiKey = geminiKey,
              aspectRatio = request.aspectRatio,
              scene = scene,
              cacheFile = kfCache,
              onStatus = { publishStatus(pct, "Ch $chNum/${chapters.size}: generating AI keyframe...") },
            )

          publishStatus(pct, "Rendering chapter $chNum/${chapters.size} (${formatDur(request.durationSec)} total)...")
          val ownerPlan = plan
          val chPrompt =
            if (scene != null && ownerPlan != null) {
              val miniPlan =
                ownerPlan.copy(
                  hook =
                    if (idx == 0) ownerPlan.hook
                    else "Seamless continuation after: ${prevScene?.caption_text ?: resultTitle}",
                  scenes = listOf(scene),
                )
              GeminiRestClient.buildNarratedOmniPrompt(
                plan = miniPlan,
                language = request.language,
                durationSec = chSec,
                style = request.style,
                aspectRatio = request.aspectRatio,
                theme = chosenTheme,
                voice = chosenVoice,
                suppressSpokenDialogue = lockTts,
              ) + " Chapter $chNum of ${chapters.size} for \"$resultTitle\". Maintain visual continuity."
            } else {
              "Create Chapter $chNum of ${chapters.size} ($chSec-second ${request.aspectRatio} segment) for a video about $cleanTopic (${request.style} style, spoken language: ${request.language}). ${chosenTheme.paletteDesc}. ${chosenVoice.promptCue}. Zero watermarks."
            }

          val (chBytes, chInteractionId) =
            gemini.generateOmniVideo(
              apiKey = geminiKey,
              topic = "$cleanTopic (Ch $chNum/${chapters.size})",
              prompt = chPrompt,
              language = request.language,
              durationSec = chSec,
              resolution = request.resolution,
              aspectRatio = request.aspectRatio,
              startImageBase64 = keyframe?.first,
              startImageMimeType = keyframe?.second ?: "image/jpeg",
            )
          if (finalInteractionId == null) finalInteractionId = chInteractionId

          withContext(Dispatchers.IO) {
            val rawTmp = File(jobDir, "ch_${chNum.toString().padStart(2, '0')}.tmp")
            rawTmp.writeBytes(chBytes)
            if (lockTts && scene != null && scene.narration.isNotBlank()) {
              publishStatus(pct, "Ch $chNum/${chapters.size}: locking ${chosenVoice.label} TTS voice...")
              applyLockedTtsTrack(
                geminiKey = geminiKey,
                mp4File = rawTmp,
                narrationText = scene.narration,
                voiceName = chosenVoice.geminiTtsVoiceName,
                styleCue = chosenVoice.promptCue,
                onProgress = {},
              )
            }
            if (chFile.exists()) chFile.delete()
            if (!rawTmp.renameTo(chFile)) {
              rawTmp.copyTo(chFile, overwrite = true)
              rawTmp.delete()
            }
          }
          chapterFiles.add(chFile)
        }

        publishStatus(88, "Stitching ${chapterFiles.size} chapters cleanly...")
        withContext(Dispatchers.IO) {
          VideoUtil.concatMp4Files(chapterFiles, outFile)
          jobDir.deleteRecursively()
        }
      }

      publishStatus(91, "Creating AI Thumbnail & Cover PNG...")
      if (request.narratedMode) {
        val thumbPrompt =
          plan?.thumbnail_prompt?.takeIf { it.isNotBlank() }
            ?: "High-contrast dramatic YouTube cover artwork for $resultTitle ($cleanTopic), ${chosenTheme.paletteDesc}, focal cinematic subject, zero text"
        runCatching {
          gemini.generateKeyframeImage(
            apiKey = geminiKey,
            prompt = thumbPrompt,
            aspectRatio = request.aspectRatio,
          )
        }.onSuccess { (imgBytes, _) ->
          withContext(Dispatchers.IO) {
            thumbFile.parentFile?.mkdirs()
            thumbFile.writeBytes(imgBytes)
          }
        }.onFailure { err ->
          if (err is CancellationException) throw err
        }
      }

      publishStatus(94, "Saving MP4 & packaging metadata...")
      var savedItem =
        withContext(Dispatchers.IO) {
          val hasThumb =
            (thumbFile.exists() && thumbFile.length() > 512L) ||
              VideoUtil.extractThumbnail(outFile, thumbFile)
          val hasCover =
            CoverGenerator.generateCoverPng(
              context = context,
              sourceThumbFile = thumbFile.takeIf { hasThumb },
              outCoverFile = coverFile,
              title = resultTitle,
              brandLabel = preferences.getBrandLabel(),
              theme = chosenTheme,
              aspectRatio = request.aspectRatio,
            )
          val actualDuration = VideoUtil.measureDurationSeconds(outFile)
          store.upsertVideo(
            VideoItem(
              id = videoId,
              title = resultTitle.take(100),
              description = resultDesc,
              hashtags = resultTags,
              topic = cleanTopic,
              mode = resultMode,
              duration_seconds = actualDuration,
              resolution = request.resolution,
              aspect_ratio = request.aspectRatio,
              template_used = chosenTheme.id,
              voice_used = chosenVoice.id,
              language = request.language,
              created_at = Instant.now().toString(),
              file_path = outFile.absolutePath,
              thumbnail_path = if (hasThumb) thumbFile.absolutePath else null,
              cover_path = if (hasCover) coverFile.absolutePath else null,
              interaction_id = finalInteractionId,
              facebook_caption = fbCaption,
              pinned_comment = pinnedComment,
              recommended_ist_slot = istSlot,
              file_size_bytes = outFile.length(),
            )
          )
        }

      var finalStatus = "Done! Auto-generated MP4, AI Thumbnail, Title, Description & Hashtags."
      if (request.autoUploadToYouTube && youTubeClient.getStatus().isAuthorized) {
        val scheduledIso =
          if (request.uploadPrivacy == "scheduled") {
            YouTubeClient.computeNextPeakIstPublishAtIso(savedItem.aspect_ratio)
          } else null
        val uploadModeLabel =
          if (scheduledIso != null) "scheduled Peak IST" else request.uploadPrivacy
        publishStatus(97, "Uploading video & AI thumbnail to YouTube ($uploadModeLabel)...")
        val thumbToUpload = (savedItem.cover_path ?: savedItem.thumbnail_path)?.let(::File)
        youTubeClient.uploadShort(
          videoFile = File(savedItem.file_path),
          title = savedItem.title,
          description = savedItem.description,
          tags = savedItem.hashtags,
          privacyStatus = if (scheduledIso != null) "private" else request.uploadPrivacy,
          isShort = savedItem.aspect_ratio != "16:9" && savedItem.duration_seconds <= 180.0,
          thumbnailFile = thumbToUpload,
          publishAtIso = scheduledIso,
        ).onSuccess { ytRes ->
          savedItem =
            store.upsertVideo(
              savedItem.copy(
                youtube_video_id = ytRes.videoId,
                youtube_url = ytRes.shortsUrl,
              )
            )
          finalStatus =
            when {
              scheduledIso != null ->
                "Scheduled for Peak IST (${ChannelRecipes.recommendedIstSlot(savedItem.aspect_ratio)})! ${ytRes.shortsUrl}"
              ytRes.thumbnailUploaded -> "Uploaded to YouTube with Thumbnail! ${ytRes.shortsUrl}"
              else -> "Uploaded to YouTube! ${ytRes.shortsUrl}"
            }
        }.onFailure { err ->
          finalStatus = "Saved locally, YouTube auto-upload failed: ${err.message}"
        }
      }

      val thumbToUploadMeta = (savedItem.cover_path ?: savedItem.thumbnail_path)?.let(::File)
      if (preferences.isAutoUploadFacebook() && metaSocialClient.hasFacebookConfig()) {
        publishStatus(98, "Auto-uploading video to Facebook Page...")
        val fbSchedIso =
          if (request.uploadPrivacy == "scheduled") {
            YouTubeClient.computeNextPeakIstPublishAtIso(savedItem.aspect_ratio)
          } else null
        metaSocialClient.uploadToFacebookPage(
          videoFile = File(savedItem.file_path),
          title = savedItem.title,
          description = savedItem.facebook_caption.ifBlank { savedItem.description },
          hashtags = savedItem.hashtags,
          thumbnailFile = thumbToUploadMeta,
          publishAtIso = fbSchedIso,
          isPrivateDraft = request.uploadPrivacy == "private",
        ).onSuccess { fbRes ->
          savedItem =
            store.upsertVideo(
              savedItem.copy(
                facebook_post_id = fbRes.mediaId,
                facebook_url = fbRes.postUrl,
              )
            )
          finalStatus = "$finalStatus • FB OK"
        }.onFailure { err ->
          finalStatus = "$finalStatus • FB err: ${err.message}"
        }
      }

      if (preferences.isAutoUploadInstagram() && metaSocialClient.hasInstagramConfig()) {
        publishStatus(99, "Auto-uploading Reel to Instagram...")
        metaSocialClient.uploadToInstagramReel(
          videoFile = File(savedItem.file_path),
          title = savedItem.title,
          description = savedItem.facebook_caption.ifBlank { savedItem.description },
          hashtags = savedItem.hashtags,
        ).onSuccess { igRes ->
          savedItem =
            store.upsertVideo(
              savedItem.copy(
                instagram_media_id = igRes.mediaId,
                instagram_url = igRes.postUrl,
              )
            )
          finalStatus = "$finalStatus • IG OK"
        }.onFailure { err ->
          finalStatus = "$finalStatus • IG err: ${err.message}"
        }
      }

      RenderStateBus.update {
        it.copy(
          isRunning = false,
          progress = 100,
          statusText = finalStatus,
          isError = false,
          completedVideo = savedItem,
          latestPlan = plan ?: it.latestPlan,
        )
      }
      onNotificationProgress("Completed", finalStatus, 100)
      return savedItem
    } catch (e: CancellationException) {
      outFile.delete()
      thumbFile.delete()
      coverFile.delete()
      RenderStateBus.update {
        it.copy(
          isRunning = false,
          isError = false,
          statusText = "Generation cancelled. Completed chapters cached for resume.",
        )
      }
      throw e
    } catch (e: Exception) {
      outFile.delete()
      thumbFile.delete()
      coverFile.delete()
      RenderStateBus.update {
        it.copy(
          isRunning = false,
          isError = true,
          statusText = "Generation failed: ${e.message}",
        )
      }
      throw e
    }
  }

  private suspend fun applyLockedTtsTrack(
    geminiKey: String,
    mp4File: File,
    narrationText: String,
    voiceName: String,
    styleCue: String,
    onProgress: () -> Unit,
  ) {
    onProgress()
    val wavBytes =
      runCatching {
        gemini.generateTtsWav(
          apiKey = geminiKey,
          text = narrationText,
          voiceName = voiceName,
          styleCue = styleCue,
        )
      }.onFailure { err ->
        if (err is CancellationException) throw err
      }.getOrNull() ?: return

    withContext(Dispatchers.IO) {
      val mixedFile = File(mp4File.parentFile, "${mp4File.nameWithoutExtension}_tts.mp4")
      val ok = VideoUtil.mixWavAudioIntoMp4(mp4File, wavBytes, mixedFile)
      if (ok && mixedFile.exists() && mixedFile.length() > 1024L) {
        mp4File.delete()
        if (!mixedFile.renameTo(mp4File)) {
          mixedFile.copyTo(mp4File, overwrite = true)
          mixedFile.delete()
        }
      } else {
        mixedFile.delete()
      }
    }
  }

  private suspend fun resolveKeyframe(
    geminiKey: String,
    aspectRatio: String,
    scene: ScenePlan?,
    cacheFile: File?,
    onStatus: (String) -> Unit,
  ): Pair<String, String>? {
    if (scene == null || !scene.use_image_to_video) return null
    val keyframePrompt =
      scene.image_prompt.ifBlank { scene.visual_prompt }.trim().takeIf { it.isNotEmpty() } ?: return null

    if (cacheFile != null && cacheFile.exists() && cacheFile.length() > 512L) {
      val cachedBytes = withContext(Dispatchers.IO) { cacheFile.readBytes() }
      return Base64.encodeToString(cachedBytes, Base64.NO_WRAP) to inferMimeType(cachedBytes)
    }

    onStatus("Generating AI keyframe image...")
    val result =
      runCatching {
        gemini.generateKeyframeImage(
          apiKey = geminiKey,
          prompt = keyframePrompt,
          aspectRatio = aspectRatio,
        )
      }
    val err = result.exceptionOrNull()
    if (err is CancellationException) throw err
    val (bytes, mimeType) = result.getOrNull() ?: return null
    if (cacheFile != null) {
      withContext(Dispatchers.IO) {
        val tmp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
        tmp.writeBytes(bytes)
        if (cacheFile.exists()) cacheFile.delete()
        if (!tmp.renameTo(cacheFile)) {
          tmp.copyTo(cacheFile, overwrite = true)
          tmp.delete()
        }
      }
    }
    return Base64.encodeToString(bytes, Base64.NO_WRAP) to mimeType.ifBlank { "image/png" }
  }

  private fun inferMimeType(bytes: ByteArray): String =
    if (bytes.size >= 4 &&
      bytes[0] == 0x89.toByte() &&
      bytes[1] == 0x50.toByte() &&
      bytes[2] == 0x4E.toByte() &&
      bytes[3] == 0x47.toByte()
    ) "image/png"
    else "image/jpeg"

  private fun formatDur(seconds: Int): String =
    if (seconds >= 60) {
      val mins = seconds / 60
      val rem = seconds % 60
      if (rem == 0) "${mins}m" else "${mins}m ${rem}s"
    } else "${seconds}s"

  private fun sanitizeKey(
    topic: String,
    durationSec: Int,
    ratio: String,
    resolution: String,
    themeId: String,
  ): String {
    val slug = topic.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(32).ifBlank { "video" }
    return "${slug}_${durationSec}s_${ratio.replace(":", "x")}_${resolution}_${themeId}"
  }

  data class RenderWorkloadEstimate(
    val durationSec: Int,
    val chapterCount: Int,
    val estimatedTtsCalls: Int,
    val maxKeyframeCalls: Int,
    val thumbnailCalls: Int,
    val summaryLine: String,
  )

  companion object {
    fun estimateRenderWorkload(
      durationSec: Int,
      narratedMode: Boolean,
      useLockedTts: Boolean,
    ): RenderWorkloadEstimate {
      val chapters = GeminiRestClient.computeChapterDurations(durationSec)
      val ttsCalls = if (narratedMode && useLockedTts) chapters.size else 0
      val thumbCalls = if (narratedMode) 1 else 0
      val summary =
        buildList {
          add("${chapters.size} Gemini Omni clip(s)")
          if (ttsCalls > 0) add("$ttsCalls TTS voice track(s)")
          if (narratedMode) add("up to ${chapters.size} AI keyframes + 1 thumbnail")
        }.joinToString(" • ")
      return RenderWorkloadEstimate(
        durationSec = durationSec,
        chapterCount = chapters.size,
        estimatedTtsCalls = ttsCalls,
        maxKeyframeCalls = if (narratedMode) chapters.size else 0,
        thumbnailCalls = thumbCalls,
        summaryLine = summary,
      )
    }
  }
}
