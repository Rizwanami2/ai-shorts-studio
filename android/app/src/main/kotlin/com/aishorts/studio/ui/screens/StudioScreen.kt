package com.aishorts.studio.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.aishorts.studio.data.AppPreferences
import com.aishorts.studio.data.ChannelRecipes
import com.aishorts.studio.data.LocalShortsStore
import com.aishorts.studio.network.AiTextClient
import com.aishorts.studio.network.GeminiRestClient
import com.aishorts.studio.network.IngestedSource
import com.aishorts.studio.network.ScriptPlan
import com.aishorts.studio.network.UrlIngestService
import com.aishorts.studio.network.VideoItem
import com.aishorts.studio.ui.components.StatusPill
import com.aishorts.studio.ui.components.StudioCard
import com.aishorts.studio.ui.components.StudioSegmentedBar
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

private val SHORT_DURATION_PRESETS = listOf(5, 10, 15)
private val LONG_DURATION_PRESETS = listOf(5, 10, 15, 60, 180, 300, 600)

private fun formatDurationLabel(seconds: Int): String =
  if (seconds >= 60) {
    val mins = seconds / 60
    val rem = seconds % 60
    if (rem == 0) "${mins}m" else "${mins}m ${rem}s"
  } else {
    "${seconds}s"
  }

private fun sanitizeJobKey(topic: String, durationSec: Int, ratio: String, resolution: String, themeId: String): String {
  val slug = topic.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(32).ifBlank { "video" }
  return "${slug}_${durationSec}s_${ratio.replace(":", "x")}_${resolution}_${themeId}"
}

private enum class StudioMode(val id: String, val label: String) {
  AI_VIDEO("video", "AI Video"),
  FROM_IMAGE("image", "From Image"),
  FROM_LINK("link", "Link -> Video"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioScreen(
  preferences: AppPreferences,
  store: LocalShortsStore,
  gemini: GeminiRestClient,
  aiText: AiTextClient,
  initialTopic: String? = null,
  onTopicConsumed: () -> Unit = {},
  onOpenSettings: () -> Unit,
  onVideoGenerated: (VideoItem) -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()

  var mode by remember { mutableStateOf(StudioMode.AI_VIDEO) }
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

  var ingestUrlInput by remember { mutableStateOf("") }
  var ingestedSource by remember { mutableStateOf<IngestedSource?>(null) }
  var isIngesting by remember { mutableStateOf(false) }

  var topic by remember { mutableStateOf("") }
  var title by remember { mutableStateOf("") }
  var description by remember { mutableStateOf("") }
  var hashtagsText by remember { mutableStateOf("#Shorts #AIShorts") }
  var scriptPlan by remember { mutableStateOf<ScriptPlan?>(null) }
  var editScriptExpanded by remember { mutableStateOf(false) }

  var startImageUri by remember { mutableStateOf<Uri?>(null) }
  var endImageUri by remember { mutableStateOf<Uri?>(null) }

  var showCustomizeSheet by remember { mutableStateOf(false) }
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

  val startPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
      if (uri != null) startImageUri = uri
    }
  val endPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
      if (uri != null) {
        endImageUri = uri
        if (duration > 10) duration = 10
      }
    }

  val activeTextProvider = preferences.getTextProvider()
  val hasTextKey = preferences.getProviderApiKey(activeTextProvider).isNotEmpty()
  val hasGeminiKey = preferences.getGeminiApiKey().isNotEmpty()
  val busy = isWritingScript || isGenerating || isIngesting || isBoostingSeo || regeneratingSceneIdx >= 0
  val effectiveDuration =
    when {
      mode == StudioMode.FROM_IMAGE && endImageUri != null -> duration.coerceIn(5, 10)
      mode == StudioMode.FROM_IMAGE -> duration.coerceIn(5, 15)
      else -> duration.coerceIn(5, GeminiRestClient.MAX_LONG_VIDEO_SECONDS)
    }
  val activeChapterCount = GeminiRestClient.computeChapterDurations(effectiveDuration).size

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

    StudioSegmentedBar(
      items = StudioMode.entries.map { it.id to it.label },
      selectedId = mode.id,
      enabled = !busy,
      onSelect = { id -> mode = StudioMode.entries.first { it.id == id } },
    )

    // Hero Creation Card
    StudioCard(highlighted = true) {
      if (mode == StudioMode.FROM_LINK) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          OutlinedTextField(
            value = ingestUrlInput,
            onValueChange = { ingestUrlInput = it },
            label = { Text("Article or GitHub URL") },
            placeholder = { Text("https://github.com/owner/repo") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.weight(1f),
          )
          Button(
            onClick = {
              scope.launch {
                isIngesting = true
                isError = false
                statusText = "Reading link content..."
                UrlIngestService.ingestUrl(ingestUrlInput)
                  .onSuccess { src ->
                    ingestedSource = src
                    if (topic.isBlank()) topic = "Explain ${src.title}"
                    statusText = "Loaded: ${src.title}"
                  }
                  .onFailure { err ->
                    isError = true
                    statusText = "Link error: ${err.message}"
                  }
                isIngesting = false
              }
            },
            enabled = !busy && ingestUrlInput.isNotBlank(),
            shape = RoundedCornerShape(12.dp),
          ) {
            Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(if (isIngesting) "..." else "Fetch")
          }
        }
        ingestedSource?.let { src ->
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
          ) {
            StatusPill(
              text = "Source: ${src.title}",
              positive = true,
              modifier = Modifier.weight(1f, fill = false),
            )
            IconButton(onClick = { ingestedSource = null }, enabled = !busy) {
              Icon(Icons.Default.Close, contentDescription = "Remove source", modifier = Modifier.size(18.dp))
            }
          }
        }
      }

      if (mode == StudioMode.FROM_IMAGE) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = { startPicker.launch("image/*") },
            enabled = !busy,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (startImageUri != null) "Start Set" else "Start Frame")
          }
          OutlinedButton(
            onClick = { endPicker.launch("image/*") },
            enabled = !busy && startImageUri != null,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (endImageUri != null) "End Set" else "End (Opt)")
          }
        }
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
          onClick = {
            if (mode == StudioMode.FROM_IMAGE) {
              duration =
                if (endImageUri != null) {
                  if (duration == 5) 10 else 5
                } else {
                  when (duration) {
                    5 -> 10
                    10 -> 15
                    else -> 5
                  }
                }
            } else {
              val idx = LONG_DURATION_PRESETS.indexOf(effectiveDuration)
              duration =
                if (idx >= 0) LONG_DURATION_PRESETS[(idx + 1) % LONG_DURATION_PRESETS.size]
                else 15
            }
          },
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

      if (mode != StudioMode.FROM_IMAGE) {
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
            val chapters = GeminiRestClient.computeChapterDurations(effectiveDuration)
            statusText =
              if (chapters.size > 1) "Drafting ${chapters.size}-chapter script (${formatDurationLabel(effectiveDuration)})..."
              else "Drafting script with ${activeTextProvider.label}..."
            try {
              val plan =
                if (chapters.size > 1) {
                  aiText.generateLongFormPlan(
                    topic = topic.trim(),
                    language = language,
                    style = style,
                    chapterDurations = chapters,
                    aspectRatio = aspectRatio,
                    recipe = selectedRecipe,
                    theme = activeTheme,
                    ingestedSource = ingestedSource,
                    onProgress = { msg -> statusText = msg },
                  )
                } else {
                  aiText.generateScriptPlan(
                    topic = topic.trim(),
                    language = language,
                    style = style,
                    sceneCount = 3,
                    aspectRatio = aspectRatio,
                    recipe = selectedRecipe,
                    theme = activeTheme,
                    ingestedSource = ingestedSource,
                  )
                }
              scriptPlan = plan
              title = plan.title
              description = plan.description
              hashtagsText = plan.hashtags.joinToString(" ") { if (it.startsWith("#")) it else "#$it" }
              statusText =
                if (chapters.size > 1) "Ready: ${plan.scenes.size} chapters (${formatDurationLabel(effectiveDuration)})!"
                else "Script & SEO package ready!"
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

      val canGenerate =
        !busy &&
          topic.isNotBlank() &&
          hasGeminiKey &&
          (mode != StudioMode.FROM_IMAGE || startImageUri != null)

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

                val chosenTheme =
                  if (autoRotateTheme) {
                    val idx = preferences.getAndAdvanceThemeIndex(ChannelRecipes.VISUAL_THEMES.size)
                    ChannelRecipes.VISUAL_THEMES[idx].also { selectedTheme = it }
                  } else selectedTheme

                val chosenVoice =
                  if (selectedVoice.id == "auto") {
                    ChannelRecipes.VOICE_PRESETS.firstOrNull { it.id == chosenTheme.recommendedVoiceId }
                      ?: selectedVoice
                  } else selectedVoice

                var resultTitle =
                  title.trim().ifEmpty {
                    if (aspectRatio == "9:16" && effectiveDuration <= 60) "$cleanTopic #Shorts" else cleanTopic
                  }
                var resultDesc = description.trim().ifEmpty { "Explore the story of $cleanTopic." }
                var resultTags =
                  parsedTags.ifEmpty {
                    if (aspectRatio == "9:16") listOf("Shorts", "Mystery", "History")
                    else listOf("Mystery", "Documentary", "History")
                  }
                var fbCaption = scriptPlan?.facebook_caption.orEmpty()
                var pinnedComment = scriptPlan?.pinned_comment.orEmpty()
                var istSlot =
                  scriptPlan?.recommended_ist_slot.orEmpty().ifBlank {
                    ChannelRecipes.recommendedIstSlot(aspectRatio)
                  }

                val chapters = GeminiRestClient.computeChapterDurations(effectiveDuration)
                var finalInteractionId: String? = null
                val resultMode: String

                if (chapters.size == 1) {
                  val singleSec = chapters.first()
                  val promptToUse: String
                  val startB64: String?
                  val endB64: String?

                  if (mode != StudioMode.FROM_IMAGE && narratedMode) {
                    val plan =
                      scriptPlan ?: run {
                        statusText = "Writing script (${chosenTheme.label})..."
                        progress = 22
                        aiText.generateScriptPlan(
                          topic = cleanTopic,
                          language = language,
                          style = style,
                          sceneCount = 3,
                          aspectRatio = aspectRatio,
                          recipe = selectedRecipe,
                          theme = chosenTheme,
                          ingestedSource = ingestedSource,
                        ).also { generated ->
                          scriptPlan = generated
                        }
                      }
                    resultTitle = title.trim().ifEmpty { plan.title }
                    resultDesc = description.trim().ifEmpty { plan.description }
                    resultTags = parsedTags.ifEmpty { plan.hashtags }
                    fbCaption = plan.facebook_caption
                    pinnedComment = plan.pinned_comment
                    istSlot =
                      plan.recommended_ist_slot.ifBlank { ChannelRecipes.recommendedIstSlot(aspectRatio) }
                    promptToUse =
                      GeminiRestClient.buildNarratedOmniPrompt(
                        plan = plan,
                        language = language,
                        durationSec = singleSec,
                        style = style,
                        aspectRatio = aspectRatio,
                        theme = chosenTheme,
                        voice = chosenVoice,
                      )
                    startB64 = null
                    endB64 = null
                    resultMode = if (mode == StudioMode.FROM_LINK) "link_narrated" else "narrated_omni"
                  } else {
                    promptToUse =
                      scriptPlan?.video_prompt?.takeIf { it.isNotBlank() }
                        ?: "Create a $aspectRatio video about $cleanTopic ($style style, spoken language: $language). ${chosenTheme.paletteDesc}. ${chosenVoice.promptCue}. Zero screen watermarks."
                    startB64 =
                      if (mode == StudioMode.FROM_IMAGE) {
                        startImageUri?.let { MediaHelper.encodeImageUriToBase64(context, it).getOrThrow() }
                      } else null
                    endB64 =
                      if (mode == StudioMode.FROM_IMAGE) {
                        endImageUri?.let { MediaHelper.encodeImageUriToBase64(context, it).getOrThrow() }
                      } else null
                    resultMode = if (mode == StudioMode.FROM_IMAGE) "image_to_video" else "text_to_video"
                  }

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
                      startImageBase64 = startB64,
                      endImageBase64 = endB64,
                    )
                  finalInteractionId = interactionId
                  withContext(Dispatchers.IO) { outFile.writeBytes(videoBytes) }
                } else {
                  val plan =
                    if (narratedMode) {
                      val existing = scriptPlan
                      val readyPlan =
                        if (existing != null && existing.scenes.size >= chapters.size) {
                          existing
                        } else {
                          statusText =
                            "Planning ${chapters.size}-chapter script (${formatDurationLabel(effectiveDuration)})..."
                          progress = 12
                          aiText.generateLongFormPlan(
                            topic = cleanTopic,
                            language = language,
                            style = style,
                            chapterDurations = chapters,
                            aspectRatio = aspectRatio,
                            recipe = selectedRecipe,
                            theme = chosenTheme,
                            ingestedSource = ingestedSource,
                            onProgress = { msg -> statusText = msg },
                          ).also { generated ->
                            scriptPlan = generated
                          }
                        }
                      resultTitle = title.trim().ifEmpty { readyPlan.title }
                      resultDesc = description.trim().ifEmpty { readyPlan.description }
                      resultTags = parsedTags.ifEmpty { readyPlan.hashtags }
                      fbCaption = readyPlan.facebook_caption
                      pinnedComment = readyPlan.pinned_comment
                      istSlot =
                        readyPlan.recommended_ist_slot.ifBlank { ChannelRecipes.recommendedIstSlot(aspectRatio) }
                      readyPlan
                    } else {
                      scriptPlan
                    }

                  resultMode =
                    when {
                      mode == StudioMode.FROM_LINK -> "link_long"
                      narratedMode -> "long_narrated"
                      else -> "long_omni"
                    }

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

                    statusText =
                      "Rendering chapter $chNum/${chapters.size} (${formatDurationLabel(effectiveDuration)} total)..."
                    val scene = plan?.scenes?.getOrNull(idx)
                    val prevScene = if (idx > 0) plan?.scenes?.getOrNull(idx - 1) else null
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

                statusText = "Creating Cover PNG & saving..."
                progress = 93
                val item =
                  withContext(Dispatchers.IO) {
                    val hasThumb = VideoUtil.extractThumbnail(outFile, thumbFile)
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
                progress = 100
                generatedVideo = item
                isError = false
                statusText =
                  "Done! Saved ${formatDurationLabel(item.duration_seconds.roundToInt())} MP4 & Cover PNG."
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
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              StatusPill(
                text = "SEO ${seoAudit.score}/100",
                positive = seoAudit.score >= 80,
              )
              StatusPill(text = "${plan.scenes.size} scenes")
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
                  Text("Scene ${index + 1}", style = MaterialTheme.typography.labelLarge)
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
              }
            }
          }
        }
      }
    }

    generatedVideo?.let { video ->
      StudioCard(highlighted = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
          Spacer(Modifier.width(8.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(video.title, style = MaterialTheme.typography.titleMedium)
            Text(
              "${video.aspect_ratio} • ${formatDurationLabel(video.duration_seconds.roundToInt())} • ${video.resolution} • ${video.template_used}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        Button(
          onClick = { onVideoGenerated(video) },
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Icon(Icons.Default.PlayArrow, contentDescription = null)
          Spacer(Modifier.width(6.dp))
          Text("Open in Library & Publish")
        }
      }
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

        if (mode != StudioMode.FROM_IMAGE) {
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
              Text("Auto-Narrated Cloud Script", style = MaterialTheme.typography.titleSmall)
              Text(
                "Generates structured script + synced voiceover",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(checked = narratedMode, onCheckedChange = { narratedMode = it })
          }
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
