package com.aishorts.studio.ui.screens

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.aishorts.studio.data.AppPreferences
import com.aishorts.studio.data.ChannelRecipes
import com.aishorts.studio.data.LocalShortsStore
import com.aishorts.studio.network.AiTextClient
import com.aishorts.studio.network.GeminiRestClient
import com.aishorts.studio.network.ScenePlan
import com.aishorts.studio.network.ScriptPlan
import com.aishorts.studio.network.VideoItem
import com.aishorts.studio.network.YouTubeClient
import com.aishorts.studio.ui.components.StatusPill
import com.aishorts.studio.ui.components.StudioCard
import com.aishorts.studio.util.CoverGenerator
import com.aishorts.studio.util.MediaHelper
import com.aishorts.studio.util.VideoUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

internal val LONG_DURATION_PRESETS = listOf(15, 30, 60, 120, 300, 480, 600)

internal fun formatDurationLabel(seconds: Int): String =
  if (seconds >= 60) {
    val mins = seconds / 60
    val rem = seconds % 60
    if (rem == 0) "${mins}m" else "${mins}m ${rem}s"
  } else {
    "${seconds}s"
  }

internal fun cycleDurationPreset(currentSeconds: Int): Int {
  val idx = LONG_DURATION_PRESETS.indexOf(currentSeconds)
  return if (idx >= 0) LONG_DURATION_PRESETS[(idx + 1) % LONG_DURATION_PRESETS.size]
  else LONG_DURATION_PRESETS.first()
}

private fun sanitizeJobKey(topic: String, durationSec: Int, ratio: String, resolution: String, themeId: String): String {
  val slug = topic.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(32).ifBlank { "video" }
  return "${slug}_${durationSec}s_${ratio.replace(":", "x")}_${resolution}_${themeId}"
}

private fun inferImageMimeType(bytes: ByteArray): String =
  when {
    bytes.size >= 4 &&
      bytes[0] == 0x89.toByte() &&
      bytes[1] == 0x50.toByte() &&
      bytes[2] == 0x4E.toByte() &&
      bytes[3] == 0x47.toByte() -> "image/png"
    bytes.size >= 12 &&
      bytes[0] == 'R'.code.toByte() &&
      bytes[1] == 'I'.code.toByte() &&
      bytes[2] == 'F'.code.toByte() &&
      bytes[3] == 'F'.code.toByte() &&
      bytes[8] == 'W'.code.toByte() &&
      bytes[9] == 'E'.code.toByte() &&
      bytes[10] == 'B'.code.toByte() &&
      bytes[11] == 'P'.code.toByte() -> "image/webp"
    else -> "image/jpeg"
  }

private suspend fun resolveKeyframeForScene(
  gemini: GeminiRestClient,
  geminiKey: String,
  aspectRatio: String,
  scene: ScenePlan?,
  cacheFile: File?,
  statusLabel: String,
  onStatus: (String) -> Unit,
): Pair<String, String>? {
  if (scene == null || !scene.use_image_to_video) return null
  val keyframePrompt = scene.image_prompt.ifBlank { scene.visual_prompt }.trim()
  if (keyframePrompt.isBlank()) return null

  if (cacheFile != null && cacheFile.exists() && cacheFile.length() > 256L) {
    val cachedBytes = withContext(Dispatchers.IO) { cacheFile.readBytes() }
    return Base64.encodeToString(cachedBytes, Base64.NO_WRAP) to inferImageMimeType(cachedBytes)
  }

  onStatus(statusLabel)
  val generated =
    runCatching {
      gemini.generateKeyframeImage(
        apiKey = geminiKey,
        prompt = keyframePrompt,
        aspectRatio = aspectRatio,
      )
    }.onFailure { err ->
      if (err is CancellationException) throw err
    }.getOrNull() ?: return null

  val (bytes, mimeType) = generated
  if (bytes.isEmpty()) return null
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
  return Base64.encodeToString(bytes, Base64.NO_WRAP) to mimeType.ifBlank { "image/jpeg" }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioScreen(
  preferences: AppPreferences,
  store: LocalShortsStore,
  gemini: GeminiRestClient,
  aiText: AiTextClient,
  youTubeClient: YouTubeClient? = null,
  initialTopic: String? = null,
  onTopicConsumed: () -> Unit = {},
  onOpenSettings: () -> Unit,
  onVideoGenerated: (VideoItem) -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()

  var narratedMode by remember { mutableStateOf(true) }
  var aspectRatio by remember { mutableStateOf("9:16") }
  var duration by remember { mutableIntStateOf(15) }
  var resolution by remember { mutableStateOf("1080p") }

  var selectedRecipe by remember { mutableStateOf(ChannelRecipes.PRESETS.first()) }
  var autoRotateTheme by remember { mutableStateOf(preferences.isAutoRotateTheme()) }
  var selectedTheme by remember {
    mutableStateOf(
      ChannelRecipes.VISUAL_THEMES[preferences.peekThemeIndex(ChannelRecipes.VISUAL_THEMES.size)]
    )
  }
  var selectedVoice by remember { mutableStateOf(ChannelRecipes.VOICE_PRESETS.first()) }
  var language by remember { mutableStateOf("en") }
  var style by remember { mutableStateOf("cinematic") }
  var autoUploadToYouTube by remember { mutableStateOf(false) }
  var autoUploadPrivacy by remember { mutableStateOf("private") }

  var topic by remember { mutableStateOf("") }
  var title by remember { mutableStateOf("") }
  var description by remember { mutableStateOf("") }
  var hashtagsText by remember { mutableStateOf("") }
  var scriptPlan by remember { mutableStateOf<ScriptPlan?>(null) }
  var scriptPlanDurationSec by remember { mutableIntStateOf(0) }
  var scriptPlanTopic by remember { mutableStateOf("") }
  var editScriptExpanded by remember { mutableStateOf(false) }

  var showCustomizeSheet by remember { mutableStateOf(false) }
  var showStudioUploadDialog by remember { mutableStateOf(false) }
  var studioUploadTitle by remember { mutableStateOf("") }
  var studioUploadDesc by remember { mutableStateOf("") }
  var studioUploadTagsText by remember { mutableStateOf("") }
  var studioUploadPrivacy by remember { mutableStateOf("private") }
  var isUploadingFromStudio by remember { mutableStateOf(false) }

  var isWritingScript by remember { mutableStateOf(false) }
  var regeneratingSceneIdx by remember { mutableIntStateOf(-1) }
  var isBoostingSeo by remember { mutableStateOf(false) }
  var isGenerating by remember { mutableStateOf(false) }
  var activeGenerationJob by remember { mutableStateOf<Job?>(null) }
  var progress by remember { mutableIntStateOf(0) }
  var statusText by remember { mutableStateOf("") }
  var isError by remember { mutableStateOf(false) }
  var generatedVideo by remember { mutableStateOf<VideoItem?>(null) }

  LaunchedEffect(initialTopic) {
    if (!initialTopic.isNullOrBlank()) {
      topic = initialTopic
      statusText = "Topic loaded! Tap Write Script or Generate."
      isError = false
      onTopicConsumed()
    }
  }

  val activeTextProvider = preferences.getTextProvider()
  val hasTextKey = preferences.getProviderApiKey(activeTextProvider).isNotEmpty()
  val hasGeminiKey = preferences.getGeminiApiKey().isNotEmpty()
  val ytStatus = youTubeClient?.getStatus()
  val busy =
    isWritingScript ||
      isGenerating ||
      isBoostingSeo ||
      isUploadingFromStudio ||
      regeneratingSceneIdx >= 0
  val effectiveDuration = duration.coerceIn(15, GeminiRestClient.MAX_LONG_VIDEO_SECONDS)
  val activeChapterCount = GeminiRestClient.computeChapterDurations(effectiveDuration).size

  LaunchedEffect(effectiveDuration) {
    val cleanTopic = topic.trim()
    if (
      narratedMode &&
      scriptPlan != null &&
      scriptPlanDurationSec != 0 &&
      scriptPlanDurationSec != effectiveDuration &&
      scriptPlanTopic == cleanTopic &&
      cleanTopic.isNotBlank() &&
      hasTextKey &&
      !isGenerating &&
      !isWritingScript
    ) {
      isWritingScript = true
      isError = false
      val activeTheme =
        if (autoRotateTheme) {
          ChannelRecipes.VISUAL_THEMES[preferences.peekThemeIndex(ChannelRecipes.VISUAL_THEMES.size)]
        } else {
          selectedTheme
        }
      statusText = "Re-timing YouTube script for ${formatDurationLabel(effectiveDuration)}..."
      try {
        val updated =
          aiText.generateAutoScriptForDuration(
            topic = cleanTopic,
            durationSec = effectiveDuration,
            language = language,
            style = style,
            aspectRatio = aspectRatio,
            recipe = selectedRecipe,
            theme = activeTheme,
            onProgress = { msg -> statusText = msg },
          )
        scriptPlan = updated
        scriptPlanDurationSec = effectiveDuration
        scriptPlanTopic = cleanTopic
        title = updated.title
        description = updated.description
        hashtagsText = updated.hashtags.joinToString(" ") { if (it.startsWith("#")) it else "#$it" }
        statusText =
          "Script updated for ${formatDurationLabel(effectiveDuration)} (${updated.scenes.size} scenes)!"
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        isError = true
        statusText = "Script re-time error: ${e.message}"
      } finally {
        isWritingScript = false
      }
    }
  }

  val parsedTags =
    hashtagsText
      .split(Regex("[\\s,]+"))
      .map { it.trim().removePrefix("#") }
      .filter { it.isNotEmpty() }

  val seoAudit =
    ChannelRecipes.auditSeoPreflight(
      title = title,
      description = description,
      hashtags = parsedTags,
      hook = scriptPlan?.hook.orEmpty(),
      aspectRatio = aspectRatio,
    )

  Column(
    modifier =
      Modifier.fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    if (!hasGeminiKey) {
      StudioCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text("Gemini API Key Required", style = MaterialTheme.typography.titleSmall)
            Text(
              "Add your key in Settings to generate cloud videos.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          TextButton(onClick = onOpenSettings) { Text("Settings") }
        }
      }
    }

    // Hero Creation Card
    StudioCard(highlighted = true) {
      Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
        StatusPill(
          text = "Autonomous AI Video • Script, Scenes, Keyframes, Voice & SFX",
          positive = true,
          icon = Icons.Default.AutoAwesome,
        )
      }

      OutlinedTextField(
        value = topic,
        onValueChange = { topic = it },
        label = { Text("What's your video about?") },
        placeholder = {
          Text(
            selectedRecipe.defaultTopicHint.ifBlank {
              "e.g. Why Archaeologists Refuse to Open Emperor Qin's Tomb"
            }
          )
        },
        trailingIcon = {
          if (topic.isNotEmpty() && !busy) {
            IconButton(onClick = { topic = "" }) {
              Icon(Icons.Default.Close, contentDescription = "Clear", modifier = Modifier.size(18.dp))
            }
          }
        },
        minLines = 3,
        maxLines = 5,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth(),
      )

      Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        ChannelRecipes.QUICK_TOPIC_CHIPS.forEach { idea ->
          SuggestionChip(
            onClick = { if (!busy) topic = idea },
            label = { Text(idea, style = MaterialTheme.typography.labelSmall) },
          )
        }
      }

      // Sleek inline configuration pill bar + Customize bottom sheet trigger
      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        FilterChip(
          selected = true,
          enabled = !busy,
          onClick = { aspectRatio = if (aspectRatio == "9:16") "16:9" else "9:16" },
          label = { Text(aspectRatio) },
        )
        FilterChip(
          selected = effectiveDuration > GeminiRestClient.MAX_SINGLE_CLIP_SECONDS,
          enabled = !busy,
          onClick = { duration = cycleDurationPreset(effectiveDuration) },
          label = {
            Text(
              if (activeChapterCount > 1) "${formatDurationLabel(effectiveDuration)} (${activeChapterCount}ch)"
              else formatDurationLabel(effectiveDuration),
            )
          },
        )
        FilterChip(
          selected = false,
          enabled = !busy,
          onClick = { resolution = if (resolution == "1080p") "720p" else "1080p" },
          label = { Text(resolution) },
        )
        FilterChip(
          selected = selectedVoice.id != "auto",
          enabled = !busy,
          onClick = {
            val idx = ChannelRecipes.VOICE_PRESETS.indexOfFirst { it.id == selectedVoice.id }
            selectedVoice =
              ChannelRecipes.VOICE_PRESETS[(idx + 1) % ChannelRecipes.VOICE_PRESETS.size]
          },
          label = { Text("Voice: ${selectedVoice.label}") },
        )
        OutlinedButton(
          onClick = { showCustomizeSheet = true },
          enabled = !busy,
          shape = RoundedCornerShape(50),
        ) {
          Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text(
            if (autoRotateTheme) "${selectedRecipe.name} • Auto"
            else "${selectedRecipe.name} • ${selectedTheme.label}",
            style = MaterialTheme.typography.labelMedium,
          )
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        LONG_DURATION_PRESETS.forEach { presetSec ->
          FilterChip(
            selected = effectiveDuration == presetSec,
            enabled = !busy,
            onClick = { duration = presetSec },
            label = { Text(formatDurationLabel(presetSec)) },
          )
        }
      }
    }

    // Primary Action Row
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      OutlinedButton(
        onClick = {
          scope.launch {
            isWritingScript = true
            isError = false
            val activeTheme =
              if (autoRotateTheme) {
                ChannelRecipes.VISUAL_THEMES[preferences.peekThemeIndex(ChannelRecipes.VISUAL_THEMES.size)]
              } else selectedTheme
            val cleanTopic = topic.trim()
            val profile = AiTextClient.computeDurationScriptProfile(effectiveDuration)
            statusText =
              "Drafting ${formatDurationLabel(effectiveDuration)} YouTube script (~${profile.totalWordBudget}w)..."
            try {
              val plan =
                aiText.generateAutoScriptForDuration(
                  topic = cleanTopic,
                  durationSec = effectiveDuration,
                  language = language,
                  style = style,
                  aspectRatio = aspectRatio,
                  recipe = selectedRecipe,
                  theme = activeTheme,
                  onProgress = { msg -> statusText = msg },
                )
              scriptPlan = plan
              scriptPlanDurationSec = effectiveDuration
              scriptPlanTopic = cleanTopic
              title = plan.title
              description = plan.description
              hashtagsText = plan.hashtags.joinToString(" ") { if (it.startsWith("#")) it else "#$it" }
              statusText =
                "Script & SEO ready for ${formatDurationLabel(effectiveDuration)} (${plan.scenes.size} scenes)!"
            } catch (e: Exception) {
              isError = true
              statusText = "Script error: ${e.message}"
            } finally {
              isWritingScript = false
            }
          }
        },
        enabled = !busy && topic.isNotBlank() && hasTextKey,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.weight(1f).height(50.dp),
      ) {
        if (isWritingScript) {
          CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
          Spacer(Modifier.width(6.dp))
          Text("Drafting...")
        } else {
          Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Write Script")
        }
      }

      val canGenerate = !busy && topic.isNotBlank() && hasGeminiKey

      if (isGenerating) {
        OutlinedButton(
          onClick = { activeGenerationJob?.cancel() },
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.weight(0.75f).height(50.dp),
        ) {
          Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(4.dp))
          Text("Cancel")
        }
      }

      Button(
        onClick = {
          activeGenerationJob =
            scope.launch {
              isGenerating = true
              isError = false
              progress = 6
              generatedVideo = null
              statusText = "Connecting to Gemini cloud..."

              val videoId = UUID.randomUUID().toString().replace("-", "").take(12)
              val outFile = store.videoFile(videoId)
              val thumbFile = store.thumbFile(videoId)
              val coverFile = store.coverFile(videoId)

              try {
                val geminiKey = preferences.getGeminiApiKey()
                val cleanTopic = topic.trim()
                val chapters = GeminiRestClient.computeChapterDurations(effectiveDuration)
                val initialTheme =
                  if (autoRotateTheme) {
                    ChannelRecipes.VISUAL_THEMES[preferences.peekThemeIndex(ChannelRecipes.VISUAL_THEMES.size)]
                  } else {
                    selectedTheme
                  }

                val plan: ScriptPlan? =
                  if (narratedMode) {
                    val existing = scriptPlan
                    val cacheMatches =
                      existing != null &&
                        scriptPlanDurationSec == effectiveDuration &&
                        scriptPlanTopic.equals(cleanTopic, ignoreCase = true) &&
                        (chapters.size == 1 || existing.scenes.size >= chapters.size)
                    if (cacheMatches) {
                      existing
                    } else {
                      val profile = AiTextClient.computeDurationScriptProfile(effectiveDuration)
                      statusText =
                        "Writing ${formatDurationLabel(effectiveDuration)} YouTube script (~${profile.totalWordBudget}w)..."
                      progress = if (chapters.size > 1) 12 else 20
                      aiText.generateAutoScriptForDuration(
                        topic = cleanTopic,
                        durationSec = effectiveDuration,
                        language = language,
                        style = style,
                        aspectRatio = aspectRatio,
                        recipe = selectedRecipe,
                        theme = initialTheme,
                        onProgress = { msg -> statusText = msg },
                      ).also { generated ->
                        scriptPlan = generated
                        scriptPlanDurationSec = effectiveDuration
                        scriptPlanTopic = cleanTopic
                      }
                    }
                  } else {
                    scriptPlan
                  }

                val chosenTheme =
                  if (autoRotateTheme) {
                    val aiTheme =
                      plan?.recommended_theme_id
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { id ->
                          ChannelRecipes.VISUAL_THEMES.firstOrNull { it.id.equals(id, ignoreCase = true) }
                        }
                    (aiTheme
                      ?: ChannelRecipes.VISUAL_THEMES[
                        preferences.getAndAdvanceThemeIndex(ChannelRecipes.VISUAL_THEMES.size)
                      ]).also { selectedTheme = it }
                  } else {
                    selectedTheme
                  }

                val chosenVoice =
                  ChannelRecipes.resolveVoicePreset(
                    selectedVoice = selectedVoice,
                    planRecommendedVoiceId = plan?.recommended_voice_id,
                    themeRecommendedVoiceId = chosenTheme.recommendedVoiceId,
                  )

                val resultTitle =
                  title.trim().ifEmpty {
                    plan?.title?.takeIf { it.isNotBlank() }
                      ?: if (aspectRatio == "9:16" && effectiveDuration <= 60) "$cleanTopic #Shorts" else cleanTopic
                  }
                val resultDesc =
                  description.trim().ifEmpty {
                    plan?.description?.takeIf { it.isNotBlank() } ?: "Explore the story of $cleanTopic."
                  }
                val resultTags =
                  parsedTags.ifEmpty {
                    plan?.hashtags?.takeIf { it.isNotEmpty() }
                      ?: if (aspectRatio == "9:16" && effectiveDuration <= 180) listOf("Shorts", "Mystery", "History")
                      else listOf("Mystery", "Documentary", "History")
                  }
                title = resultTitle
                description = resultDesc
                hashtagsText =
                  resultTags.joinToString(" ") { tag ->
                    val clean = tag.trim()
                    if (clean.startsWith("#")) clean else "#$clean"
                  }
                val fbCaption = plan?.facebook_caption.orEmpty()
                val pinnedComment = plan?.pinned_comment.orEmpty()
                val istSlot =
                  plan?.recommended_ist_slot.orEmpty().ifBlank {
                    ChannelRecipes.recommendedIstSlot(aspectRatio)
                  }

                var finalInteractionId: String? = null
                val resultMode: String

                if (chapters.size == 1) {
                  val singleSec = chapters.first()
                  val promptToUse =
                    if (narratedMode && plan != null) {
                      GeminiRestClient.buildNarratedOmniPrompt(
                        plan = plan,
                        language = language,
                        durationSec = singleSec,
                        style = style,
                        aspectRatio = aspectRatio,
                        theme = chosenTheme,
                        voice = chosenVoice,
                      )
                    } else {
                      plan?.video_prompt?.takeIf { it.isNotBlank() }
                        ?: "Create a $aspectRatio video about $cleanTopic ($style style, spoken language: $language). ${chosenTheme.paletteDesc}. ${chosenVoice.promptCue}. Zero screen watermarks."
                    }
                  resultMode = if (narratedMode) "narrated_omni" else "text_to_video"

                  val keyframeScene = plan?.scenes?.firstOrNull { it.use_image_to_video }
                  val keyframe =
                    resolveKeyframeForScene(
                      gemini = gemini,
                      geminiKey = geminiKey,
                      aspectRatio = aspectRatio,
                      scene = keyframeScene,
                      cacheFile = null,
                      statusLabel = "Generating AI keyframe image...",
                      onStatus = { statusText = it },
                    )

                  statusText = "Rendering $aspectRatio video (${chosenTheme.label})..."
                  progress = 45
                  val (videoBytes, interactionId) =
                    gemini.generateOmniVideo(
                      apiKey = geminiKey,
                      topic = cleanTopic,
                      prompt = promptToUse,
                      language = language,
                      durationSec = singleSec,
                      resolution = resolution,
                      aspectRatio = aspectRatio,
                      startImageBase64 = keyframe?.first,
                      startImageMimeType = keyframe?.second ?: "image/jpeg",
                    )
                  finalInteractionId = interactionId
                  withContext(Dispatchers.IO) { outFile.writeBytes(videoBytes) }
                } else {
                  resultMode = if (narratedMode) "long_narrated" else "long_omni"

                  val jobKey =
                    sanitizeJobKey(cleanTopic, effectiveDuration, aspectRatio, resolution, chosenTheme.id)
                  val jobDir = File(context.cacheDir, "long_jobs/$jobKey").apply { mkdirs() }
                  val chapterFiles = mutableListOf<File>()

                  for ((idx, chSec) in chapters.withIndex()) {
                    coroutineContext.ensureActive()
                    val chNum = idx + 1
                    val chFile = File(jobDir, "ch_${chNum.toString().padStart(2, '0')}.mp4")
                    progress = 16 + (idx * 70) / chapters.size

                    if (chFile.exists() && chFile.length() > 1024L) {
                      statusText = "Resuming: reusing chapter $chNum/${chapters.size}..."
                      chapterFiles.add(chFile)
                      continue
                    }

                    val scene = plan?.scenes?.getOrNull(idx)
                    val prevScene = if (idx > 0) plan?.scenes?.getOrNull(idx - 1) else null
                    val kfFile = File(jobDir, "kf_${chNum.toString().padStart(2, '0')}.bin")
                    val keyframe =
                      resolveKeyframeForScene(
                        gemini = gemini,
                        geminiKey = geminiKey,
                        aspectRatio = aspectRatio,
                        scene = scene,
                        cacheFile = kfFile,
                        statusLabel = "Ch $chNum/${chapters.size}: generating AI keyframe image...",
                        onStatus = { statusText = it },
                      )

                    statusText =
                      "Rendering chapter $chNum/${chapters.size} (${formatDurationLabel(effectiveDuration)} total)..."
                    val chPrompt =
                      if (scene != null && plan != null) {
                        val miniPlan =
                          plan.copy(
                            hook =
                              if (idx == 0) plan.hook
                              else "Seamless continuation after: ${prevScene?.caption_text ?: resultTitle}",
                            scenes = listOf(scene),
                          )
                        GeminiRestClient.buildNarratedOmniPrompt(
                          plan = miniPlan,
                          language = language,
                          durationSec = chSec,
                          style = style,
                          aspectRatio = aspectRatio,
                          theme = chosenTheme,
                          voice = chosenVoice,
                        ) + " Chapter $chNum of ${chapters.size} for \"$resultTitle\". Keep visual style, voiceover tone, and lighting continuous."
                      } else {
                        "Create Chapter $chNum of ${chapters.size} ($chSec-second $aspectRatio segment) for a video about $cleanTopic ($style style, spoken language: $language). " +
                          "${chosenTheme.paletteDesc}. ${chosenVoice.promptCue}. Maintain seamless visual continuity and zero watermarks."
                      }

                    val (chBytes, chInteractionId) =
                      gemini.generateOmniVideo(
                        apiKey = geminiKey,
                        topic = "$cleanTopic (Ch $chNum/${chapters.size})",
                        prompt = chPrompt,
                        language = language,
                        durationSec = chSec,
                        resolution = resolution,
                        aspectRatio = aspectRatio,
                        startImageBase64 = keyframe?.first,
                        startImageMimeType = keyframe?.second ?: "image/jpeg",
                      )
                    if (finalInteractionId == null) finalInteractionId = chInteractionId

                    withContext(Dispatchers.IO) {
                      val tmpFile = File(jobDir, "ch_${chNum.toString().padStart(2, '0')}.tmp")
                      tmpFile.writeBytes(chBytes)
                      if (chFile.exists()) chFile.delete()
                      if (!tmpFile.renameTo(chFile)) {
                        tmpFile.copyTo(chFile, overwrite = true)
                        tmpFile.delete()
                      }
                    }
                    chapterFiles.add(chFile)
                  }

                  statusText = "Stitching ${chapterFiles.size} cloud chapters..."
                  progress = 88
                  withContext(Dispatchers.IO) {
                    VideoUtil.concatMp4Files(chapterFiles, outFile)
                    jobDir.deleteRecursively()
                  }
                }

                statusText = "Creating AI Thumbnail & Cover PNG..."
                progress = 90
                if (narratedMode) {
                  val thumbPrompt =
                    plan?.thumbnail_prompt?.takeIf { it.isNotBlank() }
                      ?: "High-contrast dramatic YouTube cover artwork for $resultTitle ($cleanTopic), ${chosenTheme.paletteDesc}, focal cinematic subject, zero text"
                  runCatching {
                    gemini.generateKeyframeImage(
                      apiKey = geminiKey,
                      prompt = thumbPrompt,
                      aspectRatio = aspectRatio,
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
                progress = 94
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
                        aspectRatio = aspectRatio,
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
                        resolution = resolution,
                        aspect_ratio = aspectRatio,
                        template_used = chosenTheme.id,
                        voice_used = chosenVoice.id,
                        language = language,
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
                var finalStatus =
                  "Done! Auto-generated MP4, AI Thumbnail, Title, Description & Hashtags."
                if (autoUploadToYouTube && youTubeClient?.getStatus()?.isAuthorized == true) {
                  statusText = "Auto-uploading video & thumbnail to YouTube ($autoUploadPrivacy)..."
                  progress = 97
                  val thumbToUpload = (savedItem.cover_path ?: savedItem.thumbnail_path)?.let(::File)
                  youTubeClient.uploadShort(
                    videoFile = File(savedItem.file_path),
                    title = savedItem.title,
                    description = savedItem.description,
                    tags = savedItem.hashtags,
                    privacyStatus = autoUploadPrivacy,
                    isShort = savedItem.aspect_ratio != "16:9" && savedItem.duration_seconds <= 180.0,
                    thumbnailFile = thumbToUpload,
                  ).onSuccess { ytRes ->
                    savedItem =
                      store.upsertVideo(
                        savedItem.copy(
                          youtube_video_id = ytRes.videoId,
                          youtube_url = ytRes.shortsUrl,
                        )
                      )
                    finalStatus =
                      if (ytRes.thumbnailUploaded) "Uploaded to YouTube with Thumbnail! ${ytRes.shortsUrl}"
                      else "Uploaded to YouTube! ${ytRes.shortsUrl}"
                  }.onFailure { err ->
                    finalStatus =
                      "Saved locally, YouTube auto-upload failed: ${err.message}"
                  }
                }
                progress = 100
                generatedVideo = savedItem
                isError = false
                statusText = finalStatus
              } catch (_: CancellationException) {
                outFile.delete()
                thumbFile.delete()
                coverFile.delete()
                isError = false
                statusText = "Generation cancelled. Completed chapters cached for resume."
              } catch (e: Exception) {
                outFile.delete()
                thumbFile.delete()
                coverFile.delete()
                isError = true
                statusText = "Generation failed: ${e.message}"
              } finally {
                isGenerating = false
                activeGenerationJob = null
              }
            }
        },
        enabled = canGenerate,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.weight(1.3f).height(50.dp),
      ) {
        Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (isGenerating) "$progress%..." else "Generate")
      }
    }

    if (isGenerating) {
      LinearProgressIndicator(
        progress = { (progress / 100f).coerceIn(0f, 1f) },
        modifier = Modifier.fillMaxWidth(),
      )
    }

    if (statusText.isNotEmpty()) {
      Text(
        text = statusText,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
        style = MaterialTheme.typography.bodySmall,
      )
    }

    // Compact Script & SEO Preview Card (appears cleanly once script is drafted)
    scriptPlan?.let { plan ->
      StudioCard {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(title.ifBlank { plan.title }, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Row(
              modifier = Modifier.horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              StatusPill(
                text = "SEO ${seoAudit.score}/100",
                positive = seoAudit.score >= 80,
              )
              val planDur =
                plan.target_duration_seconds.takeIf { it > 0 }
                  ?: scriptPlanDurationSec.takeIf { it > 0 }
                  ?: effectiveDuration
              val totalWords =
                plan.scenes.sumOf { s ->
                  s.narration.trim().split(Regex("\\s+")).count { it.isNotEmpty() }
                }
              StatusPill(text = "${formatDurationLabel(planDur)} • ${totalWords}w")
              StatusPill(text = "${plan.scenes.size} scenes")
              if (plan.scenes.any { it.use_image_to_video }) {
                StatusPill(text = "AI Image→Video", positive = true)
              }
            }
          }
          Row {
            TextButton(
              onClick = {
                scope.launch {
                  isBoostingSeo = true
                  isError = false
                  try {
                    val (newTitle, newTags) =
                      aiText.boostSeoMetadata(
                        topic = topic.trim(),
                        title = title.trim(),
                        description = description.trim(),
                        hashtags = parsedTags,
                        hook = plan.hook,
                      )
                    title = newTitle
                    hashtagsText = newTags.joinToString(" ") { "#$it" }
                    statusText = "SEO title & hashtags boosted!"
                  } catch (e: Exception) {
                    isError = true
                    statusText = "SEO boost failed: ${e.message}"
                  } finally {
                    isBoostingSeo = false
                  }
                }
              },
              enabled = !busy && hasTextKey,
            ) {
              Text(if (isBoostingSeo) "..." else "SEO Boost")
            }
            IconButton(onClick = { editScriptExpanded = !editScriptExpanded }) {
              Icon(Icons.Default.Edit, contentDescription = "Edit Script")
            }
          }
        }

        if (!editScriptExpanded) {
          Text(
            "Hook: ${plan.hook}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (plan.sound_design_summary.isNotBlank()) {
          Text(
            "Sound: ${plan.sound_design_summary}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
          )
        }

        AnimatedVisibility(visible = editScriptExpanded) {
          Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
              value = title,
              onValueChange = { title = it },
              label = { Text("YouTube Title") },
              singleLine = true,
              enabled = !busy,
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
              value = hashtagsText,
              onValueChange = { hashtagsText = it },
              label = { Text("Hashtags") },
              singleLine = true,
              enabled = !busy,
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
              value = plan.hook,
              onValueChange = { scriptPlan = plan.copy(hook = it) },
              label = { Text("Opening Hook") },
              enabled = !busy,
              modifier = Modifier.fillMaxWidth(),
            )
            plan.scenes.forEachIndexed { index, scene ->
              StudioCard {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text("Scene ${index + 1}", style = MaterialTheme.typography.labelLarge)
                    if (scene.use_image_to_video) {
                      StatusPill(text = "AI Image→Video", positive = true)
                    }
                  }
                  TextButton(
                    onClick = {
                      scope.launch {
                        regeneratingSceneIdx = index
                        try {
                          val replaced =
                            aiText.regenerateSingleScene(
                              topic = topic.trim().ifEmpty { plan.title },
                              language = language,
                              style = style,
                              hook = plan.hook,
                              sceneIndex = index,
                              currentScene = scene,
                            )
                          val updated = plan.scenes.toMutableList()
                          updated[index] = replaced
                          scriptPlan = plan.copy(scenes = updated)
                        } catch (e: Exception) {
                          isError = true
                          statusText = "Scene repair failed: ${e.message}"
                        } finally {
                          regeneratingSceneIdx = -1
                        }
                      }
                    },
                    enabled = !busy && hasTextKey,
                  ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (regeneratingSceneIdx == index) "..." else "Rewrite")
                  }
                }
                OutlinedTextField(
                  value = scene.narration,
                  onValueChange = { txt ->
                    val updated = plan.scenes.toMutableList()
                    updated[index] = scene.copy(narration = txt)
                    scriptPlan = plan.copy(scenes = updated)
                  },
                  label = { Text("Narration") },
                  enabled = !busy,
                  modifier = Modifier.fillMaxWidth(),
                )
                val sceneDirection =
                  listOfNotNull(
                    scene.camera_motion.takeIf { it.isNotBlank() }?.let { "Camera: $it" },
                    scene.sfx_cue.takeIf { it.isNotBlank() }?.let { "SFX: $it" },
                    scene.music_cue.takeIf { it.isNotBlank() }?.let { "Music: $it" },
                  ).joinToString(" • ")
                if (sceneDirection.isNotBlank()) {
                  Text(
                    text = sceneDirection,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }
      }
    }

    generatedVideo?.let { video ->
      val coverPath = video.cover_path ?: video.thumbnail_path
      val coverBitmap =
        remember(coverPath) {
          coverPath?.let { p -> BitmapFactory.decodeFile(p)?.asImageBitmap() }
        }
      StudioCard(highlighted = true) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (coverBitmap != null) {
            Image(
              bitmap = coverBitmap,
              contentDescription = "AI Generated Thumbnail",
              contentScale = ContentScale.Crop,
              modifier = Modifier.size(width = 84.dp, height = 112.dp).clip(RoundedCornerShape(10.dp)),
            )
          } else {
            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          }
          Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(video.title, style = MaterialTheme.typography.titleMedium)
            Text(
              "${video.aspect_ratio} • ${formatDurationLabel(video.duration_seconds.roundToInt())} • ${video.resolution} • ${video.voice_used}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (video.description.isNotBlank()) {
              Text(
                video.description,
                maxLines = 2,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            if (video.hashtags.isNotEmpty()) {
              Text(
                video.hashtags.joinToString(" ") { if (it.startsWith("#")) it else "#$it" },
                maxLines = 2,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
              )
            }
            video.youtube_url?.let { url ->
              StatusPill(text = "Published on YouTube", positive = true)
            }
          }
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (video.youtube_url != null) {
            OutlinedButton(
              onClick = { MediaHelper.openUrlInBrowser(context, video.youtube_url) },
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Watch on YouTube")
            }
          } else {
            Button(
              onClick = {
                studioUploadTitle = video.title
                studioUploadDesc = video.description
                studioUploadTagsText = video.hashtags.joinToString(", ")
                studioUploadPrivacy = autoUploadPrivacy
                showStudioUploadDialog = true
              },
              enabled = !busy,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Upload to YouTube")
            }
          }
          OutlinedButton(
            onClick = { onVideoGenerated(video) },
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Library")
          }
        }
      }
    }

    if (showStudioUploadDialog && generatedVideo != null) {
      val current = generatedVideo!!
      AlertDialog(
        onDismissRequest = { if (!isUploadingFromStudio) showStudioUploadDialog = false },
        title = { Text("Upload Video & Thumbnail") },
        text = {
          Column(
            modifier = Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            StatusPill(
              text =
                if (ytStatus?.isAuthorized == true) "Connected: ${ytStatus.channelTitle ?: "YouTube"}"
                else "Connect YouTube in Settings or Share via App",
              positive = ytStatus?.isAuthorized == true,
            )
            OutlinedTextField(
              value = studioUploadTitle,
              onValueChange = { studioUploadTitle = it },
              label = { Text("Title") },
              singleLine = true,
            )
            OutlinedTextField(
              value = studioUploadDesc,
              onValueChange = { studioUploadDesc = it },
              label = { Text("Description") },
              minLines = 2,
            )
            OutlinedTextField(
              value = studioUploadTagsText,
              onValueChange = { studioUploadTagsText = it },
              label = { Text("Hashtags / Tags (comma separated)") },
              singleLine = true,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              listOf("private", "unlisted", "public").forEach { modeOpt ->
                FilterChip(
                  selected = studioUploadPrivacy == modeOpt,
                  onClick = { studioUploadPrivacy = modeOpt },
                  label = { Text(modeOpt) },
                )
              }
            }
            OutlinedButton(
              onClick = {
                showStudioUploadDialog = false
                try {
                  MediaHelper.shareToYouTubeApp(
                    context = context,
                    videoFile = File(current.file_path),
                    title = studioUploadTitle,
                    description = studioUploadDesc,
                  )
                } catch (e: Exception) {
                  isError = true
                  statusText = "Share failed: ${e.message}"
                }
              },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(6.dp))
              Text("Share to YouTube App")
            }
          }
        },
        confirmButton = {
          Button(
            onClick = {
              if (youTubeClient == null || ytStatus?.isAuthorized != true) {
                showStudioUploadDialog = false
                onOpenSettings()
                return@Button
              }
              showStudioUploadDialog = false
              scope.launch {
                isUploadingFromStudio = true
                isError = false
                statusText = "Uploading video, metadata & AI thumbnail to YouTube..."
                val tagsList =
                  studioUploadTagsText
                    .split(",")
                    .map { it.trim().removePrefix("#") }
                    .filter { it.isNotEmpty() }
                val thumbFile = (current.cover_path ?: current.thumbnail_path)?.let(::File)
                youTubeClient.uploadShort(
                  videoFile = File(current.file_path),
                  title = studioUploadTitle,
                  description = studioUploadDesc,
                  tags = tagsList,
                  privacyStatus = studioUploadPrivacy,
                  isShort = current.aspect_ratio != "16:9" && current.duration_seconds <= 180.0,
                  thumbnailFile = thumbFile,
                ).onSuccess { res ->
                  generatedVideo =
                    store.upsertVideo(
                      current.copy(
                        title = studioUploadTitle.take(100),
                        description = studioUploadDesc,
                        hashtags = tagsList,
                        youtube_video_id = res.videoId,
                        youtube_url = res.shortsUrl,
                      )
                    )
                  isError = false
                  statusText =
                    if (res.thumbnailUploaded) "Uploaded to YouTube with thumbnail! ${res.shortsUrl}"
                    else "Uploaded to YouTube! ${res.shortsUrl}"
                }.onFailure { err ->
                  isError = true
                  statusText = "Upload error: ${err.message}"
                }
                isUploadingFromStudio = false
              }
            },
          ) {
            Text(if (ytStatus?.isAuthorized == true) "Upload Now" else "Connect YouTube")
          }
        },
        dismissButton = {
          TextButton(onClick = { showStudioUploadDialog = false }) { Text("Cancel") }
        },
      )
    }
  }

  // Modern Customize Style / Template / Voice Modal Bottom Sheet
  if (showCustomizeSheet) {
    ModalBottomSheet(onDismissRequest = { showCustomizeSheet = false }) {
      Column(
        modifier =
          Modifier.fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Text("Studio Style & Cloud Options", style = MaterialTheme.typography.titleLarge)

        Text(
          "Target Duration: ${formatDurationLabel(effectiveDuration)} ($activeChapterCount ${if (activeChapterCount == 1) "clip" else "chapters"})",
          style = MaterialTheme.typography.titleSmall,
        )
        Slider(
          value = (effectiveDuration.coerceAtLeast(60) / 60f).coerceIn(1f, 10f),
          onValueChange = { mins -> duration = (mins.roundToInt().coerceIn(1, 10)) * 60 },
          valueRange = 1f..10f,
          steps = 8,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          LONG_DURATION_PRESETS.forEach { presetSec ->
            FilterChip(
              selected = effectiveDuration == presetSec,
              onClick = { duration = presetSec },
              label = { Text(formatDurationLabel(presetSec)) },
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text("Full Autonomous AI Director", style = MaterialTheme.typography.titleSmall)
            Text(
              "AI writes script, scenes, SFX, voice & keyframe images (Image→Video)",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(checked = narratedMode, onCheckedChange = { narratedMode = it })
        }

        Text("Channel Recipe", style = MaterialTheme.typography.titleSmall)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ChannelRecipes.PRESETS.forEach { preset ->
            FilterChip(
              selected = selectedRecipe.id == preset.id,
              onClick = {
                selectedRecipe = preset
                style = preset.style
              },
              label = { Text(preset.name) },
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text("Visual Template", style = MaterialTheme.typography.titleSmall)
            Text(
              if (autoRotateTheme) "Auto-Rotating 6 distinct palettes" else selectedTheme.label,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(
            checked = autoRotateTheme,
            onCheckedChange = { enabled ->
              autoRotateTheme = enabled
              preferences.setAutoRotateTheme(enabled)
            },
          )
        }
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ChannelRecipes.VISUAL_THEMES.forEach { theme ->
            FilterChip(
              selected = selectedTheme.id == theme.id,
              onClick = {
                selectedTheme = theme
                autoRotateTheme = false
                preferences.setAutoRotateTheme(false)
              },
              label = { Text(theme.label) },
            )
          }
        }

        Text("Cloud Voice Vibe", style = MaterialTheme.typography.titleSmall)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ChannelRecipes.VOICE_PRESETS.forEach { v ->
            FilterChip(
              selected = selectedVoice.id == v.id,
              onClick = { selectedVoice = v },
              label = { Text(v.label) },
            )
          }
        }

        Text("Language", style = MaterialTheme.typography.titleSmall)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          listOf("en" to "English", "bn" to "Bengali", "hi" to "Hindi", "es" to "Spanish")
            .forEach { (code, label) ->
              FilterChip(
                selected = language == code,
                onClick = { language = code },
                label = { Text(label) },
              )
            }
        }

        Text("Tone", style = MaterialTheme.typography.titleSmall)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          listOf(
            "cinematic" to "Cinematic",
            "engaging" to "Engaging",
            "educational" to "Educational",
            "storytelling" to "Story",
          ).forEach { (key, label) ->
            FilterChip(
              selected = style == key,
              onClick = { style = key },
              label = { Text(label) },
            )
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text("Auto-Upload to YouTube", style = MaterialTheme.typography.titleSmall)
            Text(
              if (ytStatus?.isAuthorized == true) {
                "Auto-publish MP4, title, description, hashtags & AI thumbnail ($autoUploadPrivacy)"
              } else {
                "Connect YouTube in Settings to enable hands-free upload"
              },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(
            checked = autoUploadToYouTube && ytStatus?.isAuthorized == true,
            enabled = ytStatus?.isAuthorized == true,
            onCheckedChange = { autoUploadToYouTube = it },
          )
        }
        if (autoUploadToYouTube && ytStatus?.isAuthorized == true) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("private", "unlisted", "public").forEach { modeOpt ->
              FilterChip(
                selected = autoUploadPrivacy == modeOpt,
                onClick = { autoUploadPrivacy = modeOpt },
                label = { Text(modeOpt) },
              )
            }
          }
        }

        Button(
          onClick = { showCustomizeSheet = false },
          shape = RoundedCornerShape(14.dp),
          modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp),
        ) {
          Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(6.dp))
          Text("Apply Settings")
        }
      }
    }
  }
}
