package com.aishorts.studio.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Delete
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
import androidx.compose.runtime.collectAsState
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
import androidx.core.content.ContextCompat
import com.aishorts.studio.data.AppPreferences
import com.aishorts.studio.data.ChannelRecipes
import com.aishorts.studio.data.LocalShortsStore
import com.aishorts.studio.network.AiTextClient
import com.aishorts.studio.network.GeminiRestClient
import com.aishorts.studio.network.MetaSocialClient
import com.aishorts.studio.network.QueuedTopic
import com.aishorts.studio.network.ScriptPlan
import com.aishorts.studio.network.VideoItem
import com.aishorts.studio.network.YouTubeClient
import com.aishorts.studio.service.AutopilotJobService
import com.aishorts.studio.service.RenderRequest
import com.aishorts.studio.service.RenderStateBus
import com.aishorts.studio.service.VideoRenderEngine
import com.aishorts.studio.service.VideoRenderService
import com.aishorts.studio.ui.components.PublishPrivacyAndScheduleSection
import com.aishorts.studio.ui.components.StatusPill
import com.aishorts.studio.ui.components.StudioCard
import com.aishorts.studio.ui.components.UploadDestinationsRow
import com.aishorts.studio.util.MediaHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File
import java.time.Instant
import java.util.UUID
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioScreen(
  preferences: AppPreferences,
  store: LocalShortsStore,
  gemini: GeminiRestClient,
  aiText: AiTextClient,
  youTubeClient: YouTubeClient? = null,
  metaSocialClient: MetaSocialClient? = null,
  initialTopic: String? = null,
  onTopicConsumed: () -> Unit = {},
  onOpenSettings: () -> Unit,
  onVideoGenerated: (VideoItem) -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val renderState by RenderStateBus.state.collectAsState()

  var narratedMode by remember { mutableStateOf(true) }
  var useLockedTts by remember { mutableStateOf(preferences.isLockedTtsVoiceEnabled()) }
  var aspectRatio by remember { mutableStateOf(preferences.getStudioAspectRatio()) }
  var duration by remember { mutableIntStateOf(preferences.getStudioDurationSec()) }
  var resolution by remember { mutableStateOf(preferences.getStudioResolution()) }

  var selectedRecipe by remember {
    mutableStateOf(
      ChannelRecipes.PRESETS.firstOrNull { it.id == preferences.getStudioRecipeId() }
        ?: ChannelRecipes.PRESETS.first()
    )
  }
  var autoRotateTheme by remember { mutableStateOf(preferences.isAutoRotateTheme()) }
  var selectedTheme by remember {
    mutableStateOf(
      ChannelRecipes.VISUAL_THEMES[preferences.peekThemeIndex(ChannelRecipes.VISUAL_THEMES.size)]
    )
  }
  var selectedVoice by remember {
    mutableStateOf(
      ChannelRecipes.VOICE_PRESETS.firstOrNull { it.id == preferences.getStudioVoiceId() }
        ?: ChannelRecipes.VOICE_PRESETS.first()
    )
  }
  var language by remember { mutableStateOf(preferences.getStudioLanguage()) }
  var style by remember { mutableStateOf(preferences.getStudioStyle()) }
  var autoUploadToYouTube by remember { mutableStateOf(preferences.isAutoUploadEnabled()) }
  var autoUploadPrivacy by remember { mutableStateOf(preferences.getAutoUploadPrivacy()) }
  var topicQueue by remember { mutableStateOf(preferences.getTopicQueue()) }
  var dailyAutopilotEnabled by remember { mutableStateOf(preferences.isDailyAutopilotEnabled()) }

  var topic by remember { mutableStateOf("") }
  var title by remember { mutableStateOf("") }
  var description by remember { mutableStateOf("") }
  var hashtagsText by remember { mutableStateOf("") }
  var scriptPlan by remember { mutableStateOf<ScriptPlan?>(null) }
  var scriptPlanDurationSec by remember { mutableIntStateOf(0) }
  var scriptPlanTopic by remember { mutableStateOf("") }
  var editScriptExpanded by remember { mutableStateOf(false) }

  var showCustomizeSheet by remember { mutableStateOf(false) }
  var showQuotaConfirmDialog by remember { mutableStateOf(false) }
  var showStudioUploadDialog by remember { mutableStateOf(false) }
  var studioUploadTitle by remember { mutableStateOf("") }
  var studioUploadDesc by remember { mutableStateOf("") }
  var studioUploadTagsText by remember { mutableStateOf("") }
  var studioUploadPrivacy by remember { mutableStateOf(autoUploadPrivacy) }
  var studioCustomScheduleIso by remember { mutableStateOf<String?>(null) }
  val metaSocial = remember(metaSocialClient) { metaSocialClient ?: MetaSocialClient(preferences) }
  var studioUploadYt by remember { mutableStateOf(youTubeClient?.getStatus()?.isAuthorized == true) }
  var studioUploadFb by remember { mutableStateOf(metaSocial.hasFacebookConfig() && preferences.isAutoUploadFacebook()) }
  var studioUploadIg by remember { mutableStateOf(metaSocial.hasInstagramConfig() && preferences.isAutoUploadInstagram()) }
  var isUploadingFromStudio by remember { mutableStateOf(false) }

  var isWritingScript by remember { mutableStateOf(false) }
  var regeneratingSceneIdx by remember { mutableIntStateOf(-1) }
  var isBoostingSeo by remember { mutableStateOf(false) }
  val isGenerating = renderState.isRunning
  var statusText by remember { mutableStateOf("") }
  var isError by remember { mutableStateOf(false) }
  var generatedVideo by remember { mutableStateOf(renderState.completedVideo) }

  val notificationPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

  fun requestNotificationPermissionIfNeeded() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
          PackageManager.PERMISSION_GRANTED
      if (!granted) {
        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
      }
    }
  }

  LaunchedEffect(renderState.statusText, renderState.isRunning, renderState.isError) {
    if (renderState.statusText.isNotBlank()) {
      statusText = renderState.statusText
      isError = renderState.isError
    }
  }

  LaunchedEffect(renderState.completedVideo?.id) {
    renderState.completedVideo?.let { done ->
      generatedVideo = done
      title = done.title
      description = done.description
      hashtagsText = done.hashtags.joinToString(" ") { if (it.startsWith("#")) it else "#$it" }
      topicQueue = preferences.getTopicQueue()
    }
  }

  LaunchedEffect(renderState.latestPlan) {
    renderState.latestPlan?.let { p ->
      scriptPlan = p
      scriptPlanDurationSec =
        p.target_duration_seconds.takeIf { it > 0 }
          ?: duration.coerceIn(15, GeminiRestClient.MAX_LONG_VIDEO_SECONDS)
      scriptPlanTopic = topic.trim().ifEmpty { renderState.activeTopic }
      if (title.isBlank()) title = p.title
      if (description.isBlank()) description = p.description
      if (hashtagsText.isBlank()) {
        hashtagsText = p.hashtags.joinToString(" ") { if (it.startsWith("#")) it else "#$it" }
      }
    }
  }

  LaunchedEffect(initialTopic) {
    if (!initialTopic.isNullOrBlank()) {
      topic = initialTopic
      statusText = "Topic loaded! Tap Write Script, + Queue, or Generate."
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
  val progress = renderState.progress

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
          onClick = {
            aspectRatio = if (aspectRatio == "9:16") "16:9" else "9:16"
            preferences.setStudioAspectRatio(aspectRatio)
          },
          label = { Text(aspectRatio) },
        )
        FilterChip(
          selected = effectiveDuration > GeminiRestClient.MAX_SINGLE_CLIP_SECONDS,
          enabled = !busy,
          onClick = {
            duration = cycleDurationPreset(effectiveDuration)
            preferences.setStudioDurationSec(duration)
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
          onClick = {
            resolution = if (resolution == "1080p") "720p" else "1080p"
            preferences.setStudioResolution(resolution)
          },
          label = { Text(resolution) },
        )
        FilterChip(
          selected = selectedVoice.id != "auto",
          enabled = !busy,
          onClick = {
            val idx = ChannelRecipes.VOICE_PRESETS.indexOfFirst { it.id == selectedVoice.id }
            selectedVoice =
              ChannelRecipes.VOICE_PRESETS[(idx + 1) % ChannelRecipes.VOICE_PRESETS.size]
            preferences.setStudioVoiceId(selectedVoice.id)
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
            onClick = {
              duration = presetSec
              preferences.setStudioDurationSec(presetSec)
            },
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

      fun dispatchForegroundRender() {
        requestNotificationPermissionIfNeeded()
        isError = false
        generatedVideo = null
        val cleanTopic = topic.trim()
        val planIfMatching =
          scriptPlan?.takeIf {
            scriptPlanDurationSec == effectiveDuration &&
              scriptPlanTopic.equals(cleanTopic, ignoreCase = true)
          }
        VideoRenderService.startSingleRender(
          context = context,
          request =
            RenderRequest(
              topic = cleanTopic,
              durationSec = effectiveDuration,
              aspectRatio = aspectRatio,
              resolution = resolution,
              voiceId = selectedVoice.id,
              language = language,
              style = style,
              recipeId = selectedRecipe.id,
              themeId = selectedTheme.id,
              autoRotateTheme = autoRotateTheme,
              narratedMode = narratedMode,
              useLockedTts = useLockedTts,
              autoUploadToYouTube = autoUploadToYouTube,
              uploadPrivacy = autoUploadPrivacy,
              customTitle = title.trim(),
              customDescription = description.trim(),
              customTags = parsedTags,
              existingPlan = planIfMatching,
            ),
        )
      }

      if (isGenerating) {
        OutlinedButton(
          onClick = { VideoRenderService.cancelRender(context) },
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
          if (effectiveDuration >= 120) showQuotaConfirmDialog = true
          else dispatchForegroundRender()
        },
        enabled = canGenerate,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.weight(1.3f).height(50.dp),
      ) {
        Icon(Icons.Default.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (isGenerating) "$progress%..." else "Generate")
      }

      if (showQuotaConfirmDialog) {
        val est =
          VideoRenderEngine.estimateRenderWorkload(
            durationSec = effectiveDuration,
            narratedMode = narratedMode,
            useLockedTts = useLockedTts,
          )
        AlertDialog(
          onDismissRequest = { showQuotaConfirmDialog = false },
          title = { Text("Start ${formatDurationLabel(effectiveDuration)} Cloud Render?") },
          text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(est.summaryLine, style = MaterialTheme.typography.bodyMedium)
              Text(
                "Runs in a background Foreground Service so you can switch apps or lock your screen safely.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          },
          confirmButton = {
            Button(
              onClick = {
                showQuotaConfirmDialog = false
                dispatchForegroundRender()
              },
            ) {
              Text("Start Render")
            }
          },
          dismissButton = {
            TextButton(onClick = { showQuotaConfirmDialog = false }) { Text("Cancel") }
          },
        )
      }
    }

    // Topic Queue & Daily Autopilot Controls
    StudioCard {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Topic Queue & Daily Autopilot", style = MaterialTheme.typography.titleSmall)
          Text(
            if (topicQueue.isEmpty()) "Queue topics to batch-render & auto-upload in background"
            else "${topicQueue.size} topic(s) queued • Runs in foreground service",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(
          checked = dailyAutopilotEnabled,
          onCheckedChange = { enabled ->
            requestNotificationPermissionIfNeeded()
            dailyAutopilotEnabled = enabled
            preferences.setDailyAutopilotEnabled(enabled)
            AutopilotJobService.syncSchedule(context, enabled)
            statusText =
              if (enabled) "Daily Autopilot scheduled (requires network & Gemini key)."
              else "Daily Autopilot paused."
          },
        )
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedButton(
          onClick = {
            val cleanTopic = topic.trim()
            if (cleanTopic.isNotEmpty()) {
              topicQueue =
                preferences.enqueueTopic(
                  QueuedTopic(
                    id = UUID.randomUUID().toString().take(8),
                    topic = cleanTopic,
                    durationSec = effectiveDuration,
                    aspectRatio = aspectRatio,
                    voiceId = selectedVoice.id,
                    addedAt = Instant.now().toString(),
                  )
                )
              topic = ""
              statusText = "Added to queue (${topicQueue.size} total)."
            }
          },
          enabled = !busy && topic.isNotBlank(),
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("+ Queue Topic")
        }
        Button(
          onClick = {
            requestNotificationPermissionIfNeeded()
            VideoRenderService.startQueueRender(
              context = context,
              autoUpload = autoUploadToYouTube,
              privacy = autoUploadPrivacy,
            )
          },
          enabled = !busy && hasGeminiKey && (topicQueue.isNotEmpty() || dailyAutopilotEnabled),
          shape = RoundedCornerShape(10.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Run Queue (${topicQueue.size})")
        }
      }
      topicQueue.take(5).forEach { queued ->
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            "${queued.topic} • ${formatDurationLabel(queued.durationSec)} • ${queued.aspectRatio}",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
          )
          IconButton(
            onClick = { topicQueue = preferences.removeQueuedTopic(queued.id) },
            enabled = !busy,
          ) {
            Icon(Icons.Default.Delete, contentDescription = "Remove queued topic", modifier = Modifier.size(16.dp))
          }
        }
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
            UploadDestinationsRow(
              ytAuthorized = ytStatus?.isAuthorized == true,
              uploadYt = studioUploadYt,
              onUploadYtChange = { studioUploadYt = it },
              fbConfigured = metaSocial.hasFacebookConfig(),
              uploadFb = studioUploadFb,
              onUploadFbChange = { studioUploadFb = it },
              igConfigured = metaSocial.hasInstagramConfig(),
              uploadIg = studioUploadIg,
              onUploadIgChange = { studioUploadIg = it },
            )
            PublishPrivacyAndScheduleSection(
              privacyMode = studioUploadPrivacy,
              onPrivacyModeChange = { studioUploadPrivacy = it },
              customScheduleIso = studioCustomScheduleIso,
              onCustomScheduleIsoChange = { studioCustomScheduleIso = it },
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              OutlinedButton(
                onClick = {
                  showStudioUploadDialog = false
                  runCatching {
                    MediaHelper.shareToYouTubeApp(
                      context = context,
                      videoFile = File(current.file_path),
                      title = studioUploadTitle,
                      description = studioUploadDesc,
                    )
                  }.onFailure { e ->
                    isError = true
                    statusText = "Share failed: ${e.message}"
                  }
                },
                modifier = Modifier.weight(1f),
              ) {
                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("YT App")
              }
              OutlinedButton(
                onClick = {
                  showStudioUploadDialog = false
                  runCatching {
                    MediaHelper.shareToFacebookApp(
                      context = context,
                      videoFile = File(current.file_path),
                      title = studioUploadTitle,
                      caption = studioUploadDesc,
                    )
                  }.onFailure { e ->
                    isError = true
                    statusText = "FB Share failed: ${e.message}"
                  }
                },
                modifier = Modifier.weight(1f),
              ) {
                Text("FB App")
              }
              OutlinedButton(
                onClick = {
                  showStudioUploadDialog = false
                  runCatching {
                    MediaHelper.shareToInstagramReels(
                      context = context,
                      videoFile = File(current.file_path),
                      caption = "$studioUploadTitle\n\n$studioUploadDesc",
                    )
                  }.onFailure { e ->
                    isError = true
                    statusText = "IG Share failed: ${e.message}"
                  }
                },
                modifier = Modifier.weight(1f),
              ) {
                Text("IG Reels")
              }
            }
          }
        },
        confirmButton = {
          Button(
            onClick = {
              val willYt = studioUploadYt && youTubeClient != null && ytStatus?.isAuthorized == true
              val willFb = studioUploadFb && metaSocial.hasFacebookConfig()
              val willIg = studioUploadIg && metaSocial.hasInstagramConfig()
              if (!willYt && !willFb && !willIg) {
                showStudioUploadDialog = false
                onOpenSettings()
                return@Button
              }
              showStudioUploadDialog = false
              scope.launch {
                isUploadingFromStudio = true
                isError = false
                statusText = "Uploading video & metadata..."
                val tagsList =
                  studioUploadTagsText
                    .split(",")
                    .map { it.trim().removePrefix("#") }
                    .filter { it.isNotEmpty() }
                val thumbFile = (current.cover_path ?: current.thumbnail_path)?.let(::File)
                val scheduledIso =
                  runCatching {
                    YouTubeClient.resolvePublishAtIso(
                      privacyMode = studioUploadPrivacy,
                      aspectRatio = current.aspect_ratio,
                      customScheduleIso = studioCustomScheduleIso,
                    )
                  }.onFailure { err ->
                    isError = true
                    statusText = err.message ?: "Invalid schedule time."
                    isUploadingFromStudio = false
                  }.getOrElse {
                    if (studioUploadPrivacy == "custom_schedule" || studioUploadPrivacy == "scheduled") {
                      return@launch
                    }
                    null
                  }
                var updatedItem =
                  current.copy(
                    title = studioUploadTitle.take(100),
                    description = studioUploadDesc,
                    hashtags = tagsList,
                  )
                val outcomes = mutableListOf<String>()
                var anyError = false
                if (willYt) {
                  youTubeClient!!.uploadShort(
                    videoFile = File(current.file_path),
                    title = studioUploadTitle,
                    description = studioUploadDesc,
                    tags = tagsList,
                    privacyStatus = if (scheduledIso != null) "private" else studioUploadPrivacy,
                    isShort = current.aspect_ratio != "16:9" && current.duration_seconds <= 180.0,
                    thumbnailFile = thumbFile,
                    publishAtIso = scheduledIso,
                  ).onSuccess { res ->
                    updatedItem = updatedItem.copy(youtube_video_id = res.videoId, youtube_url = res.shortsUrl)
                    outcomes.add("YT OK (${res.shortsUrl})")
                  }.onFailure { err ->
                    anyError = true
                    outcomes.add("YT err: ${err.message}")
                  }
                }
                if (willFb) {
                  statusText = "Uploading to Facebook Page..."
                  metaSocial.uploadToFacebookPage(
                    videoFile = File(current.file_path),
                    title = studioUploadTitle,
                    description = studioUploadDesc,
                    hashtags = tagsList,
                    thumbnailFile = thumbFile,
                    publishAtIso = scheduledIso,
                    isPrivateDraft = studioUploadPrivacy == "private",
                  ).onSuccess { fbRes ->
                    updatedItem = updatedItem.copy(facebook_post_id = fbRes.mediaId, facebook_url = fbRes.postUrl)
                    outcomes.add("FB OK")
                  }.onFailure { err ->
                    anyError = true
                    outcomes.add("FB err: ${err.message}")
                  }
                }
                if (willIg) {
                  statusText = "Uploading Reel to Instagram..."
                  metaSocial.uploadToInstagramReel(
                    videoFile = File(current.file_path),
                    title = studioUploadTitle,
                    description = studioUploadDesc,
                    hashtags = tagsList,
                  ).onSuccess { igRes ->
                    updatedItem = updatedItem.copy(instagram_media_id = igRes.mediaId, instagram_url = igRes.postUrl)
                    outcomes.add("IG OK")
                  }.onFailure { err ->
                    anyError = true
                    outcomes.add("IG err: ${err.message}")
                  }
                }
                generatedVideo = store.upsertVideo(updatedItem)
                isError = anyError && outcomes.none { it.contains("OK") }
                statusText = outcomes.joinToString(" • ")
                isUploadingFromStudio = false
              }
            },
          ) {
            Text(
              if (studioUploadYt && ytStatus?.isAuthorized == true ||
                (studioUploadFb && metaSocial.hasFacebookConfig()) ||
                (studioUploadIg && metaSocial.hasInstagramConfig())
              ) {
                "Upload Now"
              } else {
                "Connect Platforms"
              },
            )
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
          onValueChange = { mins ->
            duration = (mins.roundToInt().coerceIn(1, 10)) * 60
            preferences.setStudioDurationSec(duration)
          },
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
              onClick = {
                duration = presetSec
                preferences.setStudioDurationSec(presetSec)
              },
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

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text("Locked Studio TTS Voice", style = MaterialTheme.typography.titleSmall)
            Text(
              "Synthesize exact ${selectedVoice.label} timbre via Gemini 3.8 TTS & mix over SFX bed",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(
            checked = useLockedTts,
            onCheckedChange = {
              useLockedTts = it
              preferences.setLockedTtsVoiceEnabled(it)
            },
          )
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
                preferences.setStudioRecipeId(preset.id)
                preferences.setStudioStyle(style)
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
              onClick = {
                selectedVoice = v
                preferences.setStudioVoiceId(v.id)
              },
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
                onClick = {
                  language = code
                  preferences.setStudioLanguage(code)
                },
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
              onClick = {
                style = key
                preferences.setStudioStyle(key)
              },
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
            Text("Auto-Upload (YT / FB / IG)", style = MaterialTheme.typography.titleSmall)
            Text(
              if (ytStatus?.isAuthorized == true || metaSocial.hasFacebookConfig() || metaSocial.hasInstagramConfig()) {
                val active =
                  listOfNotNull(
                    if (ytStatus?.isAuthorized == true) "YouTube" else null,
                    if (metaSocial.hasFacebookConfig() && preferences.isAutoUploadFacebook()) "Facebook" else null,
                    if (metaSocial.hasInstagramConfig() && preferences.isAutoUploadInstagram()) "Instagram" else null,
                  ).joinToString(" + ").ifBlank { "YouTube" }
                "Auto-publish MP4, metadata & thumbnail to $active ($autoUploadPrivacy)"
              } else {
                "Connect YouTube / Facebook / Instagram in Settings for hands-free upload"
              },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(
            checked = autoUploadToYouTube && ytStatus?.isAuthorized == true,
            enabled = ytStatus?.isAuthorized == true,
            onCheckedChange = {
              autoUploadToYouTube = it
              preferences.setAutoUploadEnabled(it)
            },
          )
        }
        if (autoUploadToYouTube && ytStatus?.isAuthorized == true) {
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("private", "unlisted", "public", "scheduled").forEach { modeOpt ->
              FilterChip(
                selected = autoUploadPrivacy == modeOpt,
                onClick = {
                  autoUploadPrivacy = modeOpt
                  preferences.setAutoUploadPrivacy(modeOpt)
                },
                label = { Text(if (modeOpt == "scheduled") "Peak IST" else modeOpt) },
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
