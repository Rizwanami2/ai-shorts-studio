package com.aishorts.studio.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.SuggestionChip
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
import com.aishorts.studio.util.CoverGenerator
import com.aishorts.studio.util.MediaHelper
import com.aishorts.studio.util.VideoUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.UUID

private enum class CreateMode(val label: String) {
  OMNI_TEXT("Text to Video"),
  OMNI_IMAGE("Image to Video"),
  NARRATED("AI Narrated"),
}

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

  var mode by remember { mutableStateOf(CreateMode.NARRATED) }
  var aspectRatio by remember { mutableStateOf("9:16") }
  var selectedRecipe by remember { mutableStateOf(ChannelRecipes.PRESETS.first()) }
  var autoRotateTheme by remember { mutableStateOf(preferences.isAutoRotateTheme()) }
  var selectedTheme by remember {
    mutableStateOf(
      ChannelRecipes.VISUAL_THEMES[preferences.peekThemeIndex(ChannelRecipes.VISUAL_THEMES.size)]
    )
  }
  var selectedVoice by remember { mutableStateOf(ChannelRecipes.VOICE_PRESETS.first()) }

  var showUrlIngest by remember { mutableStateOf(false) }
  var ingestUrlInput by remember { mutableStateOf("") }
  var ingestedSource by remember { mutableStateOf<IngestedSource?>(null) }
  var isIngesting by remember { mutableStateOf(false) }

  var topic by remember { mutableStateOf("") }
  var videoPrompt by remember { mutableStateOf("") }
  var title by remember { mutableStateOf("") }
  var description by remember { mutableStateOf("") }
  var hashtagsText by remember { mutableStateOf("#Shorts #AIShorts") }
  var scriptPlan by remember { mutableStateOf<ScriptPlan?>(null) }

  var language by remember { mutableStateOf("en") }
  var style by remember { mutableStateOf("cinematic") }
  var duration by remember { mutableIntStateOf(15) }
  var resolution by remember { mutableStateOf("1080p") }

  var startImageUri by remember { mutableStateOf<Uri?>(null) }
  var endImageUri by remember { mutableStateOf<Uri?>(null) }

  var isWritingScript by remember { mutableStateOf(false) }
  var regeneratingSceneIdx by remember { mutableIntStateOf(-1) }
  var isBoostingSeo by remember { mutableStateOf(false) }
  var showSeoDetails by remember { mutableStateOf(false) }
  var isGenerating by remember { mutableStateOf(false) }
  var progress by remember { mutableIntStateOf(0) }
  var statusText by remember { mutableStateOf("") }
  var isError by remember { mutableStateOf(false) }
  var generatedVideo by remember { mutableStateOf<VideoItem?>(null) }

  LaunchedEffect(initialTopic) {
    if (!initialTopic.isNullOrBlank()) {
      topic = initialTopic
      statusText = "Topic loaded into Studio! Tap AI Write Script to build your video."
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
    if (mode == CreateMode.OMNI_IMAGE && endImageUri != null && duration > 10) 10 else duration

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
        .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    if (!hasGeminiKey) {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            "Add your Gemini API Key in Settings for cloud video generation.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.weight(1f),
          )
          TextButton(onClick = onOpenSettings) { Text("Settings") }
        }
      }
    }

    Text("Video Format & Cloud Mode", style = MaterialTheme.typography.titleSmall)
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      FilterChip(
        selected = aspectRatio == "9:16",
        enabled = !busy,
        onClick = {
          aspectRatio = "9:16"
          if (!hashtagsText.contains("Shorts", ignoreCase = true)) {
            hashtagsText = "#Shorts $hashtagsText".trim()
          }
        },
        label = { Text("9:16 Short / Reel") },
      )
      FilterChip(
        selected = aspectRatio == "16:9",
        enabled = !busy,
        onClick = { aspectRatio = "16:9" },
        label = { Text("16:9 Widescreen") },
      )
    }

    Row(
      modifier = Modifier.horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      CreateMode.entries.forEach { entry ->
        FilterChip(
          selected = mode == entry,
          enabled = !busy,
          onClick = { mode = entry },
          label = { Text(entry.label) },
        )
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
          enabled = !busy,
          onClick = {
            selectedRecipe = preset
            style = preset.style
          },
          label = { Text(preset.name) },
        )
      }
    }

    // 6 Distinct Repetitious-Safe Visual Themes
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text("Visual Template (Repetitious-Safe)", style = MaterialTheme.typography.titleSmall)
            Text(
              if (autoRotateTheme) "Auto-rotates between 6 distinct templates per video"
              else "Manual template lock: ${selectedTheme.label}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(
            checked = autoRotateTheme,
            enabled = !busy,
            onCheckedChange = { enabled ->
              autoRotateTheme = enabled
              preferences.setAutoRotateTheme(enabled)
            },
          )
        }
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          ChannelRecipes.VISUAL_THEMES.forEach { theme ->
            FilterChip(
              selected = selectedTheme.id == theme.id,
              enabled = !busy,
              onClick = {
                selectedTheme = theme
                autoRotateTheme = false
                preferences.setAutoRotateTheme(false)
              },
              label = { Text(theme.label) },
            )
          }
        }
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      TextButton(onClick = { showUrlIngest = !showUrlIngest }, enabled = !busy) {
        Icon(Icons.Default.Link, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text(if (showUrlIngest) "Hide URL / Repo Ingest" else "From Link / GitHub Repo")
      }
      ingestedSource?.let {
        IconButton(onClick = { ingestedSource = null }, enabled = !busy) {
          Icon(Icons.Default.Close, contentDescription = "Clear source")
        }
      }
    }

    if (showUrlIngest) {
      Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = ingestUrlInput,
            onValueChange = { ingestUrlInput = it },
            label = { Text("GitHub Repo or Article URL") },
            placeholder = { Text("https://github.com/owner/repo") },
            singleLine = true,
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
          )
          Button(
            onClick = {
              scope.launch {
                isIngesting = true
                isError = false
                statusText = "Fetching public URL / repo context..."
                UrlIngestService.ingestUrl(ingestUrlInput)
                  .onSuccess { src ->
                    ingestedSource = src
                    if (topic.isBlank()) {
                      topic = "Explain ${src.title}"
                    }
                    statusText = "Loaded source: ${src.title}"
                  }
                  .onFailure { err ->
                    isError = true
                    statusText = "URL ingest failed: ${err.message}"
                  }
                isIngesting = false
              }
            },
            enabled = !busy && ingestUrlInput.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(if (isIngesting) "Fetching Source..." else "Fetch & Ground Facts")
          }
        }
      }
    }

    ingestedSource?.let { src ->
      Text(
        "Source attached: ${src.title} (${src.sourceType})",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
      )
    }

    OutlinedTextField(
      value = topic,
      onValueChange = { topic = it },
      label = { Text("Topic / Idea") },
      placeholder = {
        Text(
          selectedRecipe.defaultTopicHint.ifBlank {
            "e.g. Why Archaeologists Refuse to Open Emperor Qin's Tomb"
          }
        )
      },
      minLines = 2,
      maxLines = 4,
      enabled = !busy,
      modifier = Modifier.fillMaxWidth(),
    )

    Row(
      modifier = Modifier.horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      ChannelRecipes.QUICK_TOPIC_CHIPS.forEach { suggestion ->
        SuggestionChip(
          onClick = { if (!busy) topic = suggestion },
          label = { Text(suggestion) },
        )
      }
    }

    OutlinedButton(
      onClick = {
        scope.launch {
          isWritingScript = true
          isError = false
          val activeTheme =
            if (autoRotateTheme) {
              ChannelRecipes.VISUAL_THEMES[preferences.peekThemeIndex(ChannelRecipes.VISUAL_THEMES.size)]
            } else selectedTheme
          val effectiveVoice =
            if (selectedVoice.id == "auto") {
              ChannelRecipes.VOICE_PRESETS.firstOrNull { it.id == activeTheme.recommendedVoiceId }
                ?: selectedVoice
            } else selectedVoice

          statusText = "Writing script with ${activeTextProvider.label} (${activeTheme.label})..."
          try {
            val plan =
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
            scriptPlan = plan
            title = plan.title
            description = plan.description
            hashtagsText =
              plan.hashtags.joinToString(" ") { tag ->
                if (tag.startsWith("#")) tag else "#$tag"
              }
            videoPrompt =
              if (mode == CreateMode.NARRATED) {
                GeminiRestClient.buildNarratedOmniPrompt(
                  plan = plan,
                  language = language,
                  durationSec = effectiveDuration,
                  style = style,
                  aspectRatio = aspectRatio,
                  theme = activeTheme,
                  voice = effectiveVoice,
                )
              } else {
                plan.video_prompt
              }
            statusText = "Script & upload package ready! Edit scenes or tap Generate Video."
          } catch (e: Exception) {
            isError = true
            statusText = "Script error: ${e.message}"
          } finally {
            isWritingScript = false
          }
        }
      },
      enabled = !busy && topic.isNotBlank() && hasTextKey,
      modifier = Modifier.fillMaxWidth(),
    ) {
      if (isWritingScript) {
        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(8.dp))
        Text("Writing AI Script...")
      } else {
        Icon(Icons.Default.AutoAwesome, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text("AI Write Script, Cover Title & Tags")
      }
    }

    if (mode == CreateMode.OMNI_IMAGE) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedButton(
          onClick = { startPicker.launch("image/*") },
          enabled = !busy,
          modifier = Modifier.weight(1f),
        ) {
          Icon(Icons.Default.Image, contentDescription = null)
          Spacer(Modifier.width(6.dp))
          Text(if (startImageUri != null) "Start Set" else "Start Frame")
        }
        OutlinedButton(
          onClick = { endPicker.launch("image/*") },
          enabled = !busy && startImageUri != null,
          modifier = Modifier.weight(1f),
        ) {
          Icon(Icons.Default.Image, contentDescription = null)
          Spacer(Modifier.width(6.dp))
          Text(if (endImageUri != null) "End Set" else "End Frame (Opt)")
        }
      }
    }

    scriptPlan?.let { plan ->
      Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Scene Script Repair Studio", style = MaterialTheme.typography.titleSmall)
            if (mode == CreateMode.NARRATED) {
              TextButton(
                onClick = {
                  videoPrompt =
                    GeminiRestClient.buildNarratedOmniPrompt(
                      plan = plan,
                      language = language,
                      durationSec = effectiveDuration,
                      style = style,
                      aspectRatio = aspectRatio,
                      theme = selectedTheme,
                      voice = selectedVoice,
                    )
                  statusText = "Rebuilt cloud prompt from edited scenes."
                },
                enabled = !busy,
              ) {
                Text("Sync Prompt")
              }
            }
          }

          OutlinedTextField(
            value = plan.hook,
            onValueChange = { updatedHook -> scriptPlan = plan.copy(hook = updatedHook) },
            label = { Text("Opening Hook") },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth(),
          )

          plan.scenes.forEachIndexed { index, scene ->
            Card(
              colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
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
                        isError = false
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
                          val newScenes = plan.scenes.toMutableList()
                          newScenes[index] = replaced
                          scriptPlan = plan.copy(scenes = newScenes)
                          statusText = "Regenerated Scene ${index + 1}."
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
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (regeneratingSceneIdx == index) "Fixing..." else "Regenerate")
                  }
                }
                OutlinedTextField(
                  value = scene.narration,
                  onValueChange = { txt ->
                    val newScenes = plan.scenes.toMutableList()
                    newScenes[index] = scene.copy(narration = txt)
                    scriptPlan = plan.copy(scenes = newScenes)
                  },
                  label = { Text("Narration") },
                  enabled = !busy,
                  modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                  value = scene.visual_prompt,
                  onValueChange = { txt ->
                    val newScenes = plan.scenes.toMutableList()
                    newScenes[index] = scene.copy(visual_prompt = txt)
                    scriptPlan = plan.copy(scenes = newScenes)
                  },
                  label = { Text("Visual Prompt") },
                  enabled = !busy,
                  modifier = Modifier.fillMaxWidth(),
                )
              }
            }
          }
        }
      }
    }

    OutlinedTextField(
      value = videoPrompt,
      onValueChange = { videoPrompt = it },
      label = { Text("Visual / Narration Prompt (Optional)") },
      placeholder = { Text("Auto-built from topic, theme & script if left blank") },
      minLines = 2,
      maxLines = 4,
      enabled = !busy,
      modifier = Modifier.fillMaxWidth(),
    )

    OutlinedTextField(
      value = title,
      onValueChange = { title = it },
      label = { Text("Video / Cover Title") },
      singleLine = true,
      enabled = !busy,
      modifier = Modifier.fillMaxWidth(),
    )

    OutlinedTextField(
      value = description,
      onValueChange = { description = it },
      label = { Text("Description (Source credits go here, not on screen)") },
      minLines = 2,
      maxLines = 3,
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

    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            "SEO Preflight Score: ${seoAudit.score}/100",
            style = MaterialTheme.typography.titleSmall,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { showSeoDetails = !showSeoDetails }) {
              Text(if (showSeoDetails) "Hide" else "Checks")
            }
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
                        hook = scriptPlan?.hook.orEmpty(),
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
              enabled = !busy && hasTextKey && (topic.isNotBlank() || title.isNotBlank()),
            ) {
              Text(if (isBoostingSeo) "Boosting..." else "AI Boost SEO")
            }
          }
        }
        if (showSeoDetails) {
          seoAudit.checks.forEach { chk ->
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                if (chk.passed) Icons.Default.Check else Icons.Default.Close,
                contentDescription = null,
                tint = if (chk.passed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                modifier = Modifier.size(16.dp),
              )
              Spacer(Modifier.width(6.dp))
              Text(
                "${chk.label}: ${chk.tip}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }

    Text("Cloud Narrator Voice Vibe", style = MaterialTheme.typography.titleSmall)
    Row(
      modifier = Modifier.horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      ChannelRecipes.VOICE_PRESETS.forEach { voice ->
        FilterChip(
          selected = selectedVoice.id == voice.id,
          enabled = !busy,
          onClick = { selectedVoice = voice },
          label = { Text(voice.label) },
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
            enabled = !busy,
            onClick = { language = code },
            label = { Text(label) },
          )
        }
    }

    Text("Tone & Style", style = MaterialTheme.typography.titleSmall)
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
          enabled = !busy,
          onClick = { style = key },
          label = { Text(label) },
        )
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Column(modifier = Modifier.weight(1f)) {
        Text("Duration (Max 15s initial, 30s ext)", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          val durations =
            if (mode == CreateMode.OMNI_IMAGE && endImageUri != null) listOf(5, 10)
            else listOf(5, 10, 15)
          durations.forEach { sec ->
            FilterChip(
              selected = effectiveDuration == sec,
              enabled = !busy,
              onClick = { duration = sec },
              label = { Text("${sec}s") },
            )
          }
        }
      }

      Column {
        Text("Quality", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          listOf("720p", "1080p").forEach { res ->
            FilterChip(
              selected = resolution == res,
              enabled = !busy,
              onClick = { resolution = res },
              label = { Text(res) },
            )
          }
        }
      }
    }

    val canGenerate =
      !busy &&
        topic.isNotBlank() &&
        hasGeminiKey &&
        (mode != CreateMode.OMNI_IMAGE || startImageUri != null)

    Button(
      onClick = {
        scope.launch {
          isGenerating = true
          isError = false
          progress = 10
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
              } else {
                selectedTheme
              }
            val chosenVoice =
              if (selectedVoice.id == "auto") {
                ChannelRecipes.VOICE_PRESETS.firstOrNull { it.id == chosenTheme.recommendedVoiceId }
                  ?: selectedVoice
              } else {
                selectedVoice
              }

            var resultTitle =
              title.trim().ifEmpty {
                if (aspectRatio == "9:16") "$cleanTopic #Shorts" else cleanTopic
              }
            var resultDesc = description.trim().ifEmpty { "Explore the story of $cleanTopic." }
            var resultTags = parsedTags.ifEmpty {
              if (aspectRatio == "9:16") listOf("Shorts", "Mystery", "History")
              else listOf("Mystery", "Documentary", "History")
            }
            var fbCaption = scriptPlan?.facebook_caption.orEmpty()
            var pinnedComment = scriptPlan?.pinned_comment.orEmpty()
            var istSlot =
              scriptPlan?.recommended_ist_slot.orEmpty().ifBlank {
                ChannelRecipes.recommendedIstSlot(aspectRatio)
              }

            val promptToUse: String?
            val resultMode: String
            val startB64: String?
            val endB64: String?

            if (mode == CreateMode.NARRATED) {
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
              istSlot = plan.recommended_ist_slot.ifBlank { ChannelRecipes.recommendedIstSlot(aspectRatio) }
              promptToUse =
                videoPrompt.trim().ifEmpty {
                  GeminiRestClient.buildNarratedOmniPrompt(
                    plan = plan,
                    language = language,
                    durationSec = effectiveDuration,
                    style = style,
                    aspectRatio = aspectRatio,
                    theme = chosenTheme,
                    voice = chosenVoice,
                  )
                }
              startB64 = null
              endB64 = null
              resultMode = "narrated_omni"
            } else {
              promptToUse =
                videoPrompt.trim().ifEmpty {
                  scriptPlan?.video_prompt?.takeIf { it.isNotBlank() }
                    ?: "Create a $aspectRatio video about $cleanTopic. ${chosenTheme.paletteDesc}. ${chosenVoice.promptCue}. Zero screen watermarks."
                }
              startB64 =
                if (mode == CreateMode.OMNI_IMAGE) {
                  startImageUri?.let { MediaHelper.encodeImageUriToBase64(context, it).getOrThrow() }
                } else null
              endB64 =
                if (mode == CreateMode.OMNI_IMAGE) {
                  endImageUri?.let { MediaHelper.encodeImageUriToBase64(context, it).getOrThrow() }
                } else null
              resultMode = if (mode == CreateMode.OMNI_IMAGE) "image_to_video" else "text_to_video"
            }

            statusText = "Rendering $aspectRatio video (${chosenTheme.label}) in Gemini cloud..."
            progress = 45
            val (videoBytes, interactionId) =
              gemini.generateOmniVideo(
                apiKey = geminiKey,
                topic = cleanTopic,
                prompt = promptToUse,
                language = language,
                durationSec = effectiveDuration,
                resolution = resolution,
                aspectRatio = aspectRatio,
                startImageBase64 = startB64,
                endImageBase64 = endB64,
              )

            statusText = "Generating Cover PNG & saving locally..."
            progress = 90
            val item =
              withContext(Dispatchers.IO) {
                outFile.writeBytes(videoBytes)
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
                    interaction_id = interactionId,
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
            statusText = "Video & Cover PNG ready (${chosenTheme.label})!"
          } catch (e: Exception) {
            outFile.delete()
            thumbFile.delete()
            coverFile.delete()
            isError = true
            statusText = "Generation failed: ${e.message}"
          } finally {
            isGenerating = false
          }
        }
      },
      enabled = canGenerate,
      modifier = Modifier.fillMaxWidth().height(52.dp),
    ) {
      Icon(Icons.Default.MovieCreation, contentDescription = null)
      Spacer(Modifier.width(8.dp))
      Text(if (isGenerating) "Generating ($progress%)..." else "Generate Video + Cover PNG")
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
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.bodyMedium,
      )
    }

    generatedVideo?.let { video ->
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
      ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
          Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text(video.title, style = MaterialTheme.typography.titleMedium)
          }
          Text(
            "${video.aspect_ratio} • ${video.duration_seconds}s • ${video.resolution} • Theme: ${video.template_used}",
            style = MaterialTheme.typography.bodySmall,
          )
          Button(
            onClick = { onVideoGenerated(video) },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Watch, Cover PNG & Upload Package")
          }
        }
      }
    }
  }
}
