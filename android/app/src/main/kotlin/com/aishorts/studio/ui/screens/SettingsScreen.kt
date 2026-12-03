package com.aishorts.studio.ui.screens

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.aishorts.studio.BuildConfig
import com.aishorts.studio.data.AppPreferences
import com.aishorts.studio.network.AiTextProvider
import com.aishorts.studio.network.AppUpdateInfo
import com.aishorts.studio.network.GeminiRestClient
import com.aishorts.studio.network.YouTubeClient
import com.aishorts.studio.util.GitHubUpdater
import com.aishorts.studio.util.MediaHelper
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun SettingsScreen(
  preferences: AppPreferences,
  gemini: GeminiRestClient,
  youTubeClient: YouTubeClient,
  pendingUpdateInfo: AppUpdateInfo? = null,
  pendingApkFile: File? = null,
  onUpdateStateChanged: (AppUpdateInfo?, File?) -> Unit = { _, _ -> },
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()

  // GitHub Auto-Updater state
  var githubRepoInput by remember { mutableStateOf(preferences.getGitHubRepo()) }
  var autoCheckUpdates by remember { mutableStateOf(preferences.isAutoCheckUpdates()) }
  var autoDownloadUpdates by remember { mutableStateOf(preferences.isAutoDownloadUpdates()) }
  var isCheckingUpdate by remember { mutableStateOf(false) }
  var isDownloadingApk by remember { mutableStateOf(false) }
  var downloadProgress by remember { mutableIntStateOf(0) }
  var updateInfo by remember { mutableStateOf(pendingUpdateInfo) }
  var downloadedApk by remember { mutableStateOf(pendingApkFile) }
  var updateStatus by remember {
    mutableStateOf(
      if (preferences.getGitHubRepo().isBlank()) {
        "Set your GitHub repo (owner/repo) once published to enable one-click / auto updates."
      } else {
        "Configured repo: ${preferences.getGitHubRepo()}"
      }
    )
  }

  // Gemini API Key
  var apiKeyInput by remember { mutableStateOf(preferences.getGeminiApiKey()) }
  var keyStatus by remember {
    mutableStateOf("Saved key: ${AppPreferences.maskApiKey(preferences.getGeminiApiKey())}")
  }
  var isTestingKey by remember { mutableStateOf(false) }

  // Extra Text AI Provider
  var selectedProvider by remember { mutableStateOf(preferences.getTextProvider()) }
  var extraProviderKey by remember { mutableStateOf(preferences.getProviderApiKey(selectedProvider)) }
  var customTextModel by remember { mutableStateOf(preferences.getCustomTextModel()) }
  var providerStatus by remember { mutableStateOf("") }

  // Channel Strategy & Brand
  var brandLabelInput by remember { mutableStateOf(preferences.getBrandLabel()) }
  var nicheInput by remember { mutableStateOf(preferences.getChannelNiche()) }
  var audienceInput by remember { mutableStateOf(preferences.getTargetAudience()) }
  var blockedInput by remember { mutableStateOf(preferences.getBlockedTopics()) }
  var strategyStatus by remember { mutableStateOf("") }

  // YouTube Public API Key + OAuth
  var ytPublicKeyInput by remember { mutableStateOf(preferences.getYouTubePublicApiKey()) }
  var ytStatus by remember { mutableStateOf(youTubeClient.getStatus()) }
  var secretsJsonInput by remember { mutableStateOf("") }
  var ytMessage by remember { mutableStateOf("") }
  var isConnectingYt by remember { mutableStateOf(false) }

  val secretsFilePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
      if (uri != null) {
        scope.launch {
          MediaHelper.readTextFromUri(context, uri)
            .onSuccess { content ->
              secretsJsonInput = content
              ytMessage = "Loaded file. Tap Save JSON below."
            }
            .onFailure { err -> ytMessage = "Failed to read file: ${err.message}" }
        }
      }
    }

  val startApkDownload: (AppUpdateInfo) -> Unit = { info ->
    val dlUrl = info.apkDownloadUrl
    if (dlUrl == null) {
      updateStatus = "Release ${info.tagName} has no .apk asset attached."
    } else {
      scope.launch {
        isDownloadingApk = true
        downloadProgress = 0
        updateStatus = "Downloading ${info.apkName ?: "update.apk"}..."
        GitHubUpdater.downloadApk(
          context = context,
          downloadUrl = dlUrl,
          fileName = info.apkName,
          onProgress = { pct -> downloadProgress = pct },
        ).onSuccess { file ->
          downloadedApk = file
          onUpdateStateChanged(info, file)
          updateStatus = "Downloaded ${info.tagName}! Tap Install Update below."
          if (GitHubUpdater.canInstallPackages(context)) {
            GitHubUpdater.launchApkInstaller(context, file)
          }
        }.onFailure { err ->
          updateStatus = "Download failed: ${err.message}"
        }
        isDownloadingApk = false
      }
    }
  }

  Column(
    modifier =
      Modifier.fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    // 1. GitHub Auto-Update Card
    Card(
      colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(Icons.Default.SystemUpdate, contentDescription = null)
          Spacer(Modifier.width(8.dp))
          Text(
            "App Auto-Update (GitHub Releases)",
            style = MaterialTheme.typography.titleMedium,
          )
        }
        Text(
          "Current version: v${BuildConfig.VERSION_NAME}. Save your GitHub repository below — whenever you publish a new GitHub Release with an .apk file, the app will detect & download updates automatically.",
          style = MaterialTheme.typography.bodySmall,
        )

        OutlinedTextField(
          value = githubRepoInput,
          onValueChange = { githubRepoInput = it },
          label = { Text("GitHub Repo (owner/repo or URL)") },
          placeholder = { Text("e.g. username/ai-shorts-studio") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = {
              val trimmed = githubRepoInput.trim()
              if (trimmed.isEmpty()) {
                preferences.setGitHubRepo("")
                updateInfo = null
                downloadedApk = null
                onUpdateStateChanged(null, null)
                updateStatus = "Cleared GitHub update repo."
              } else {
                val slug = GitHubUpdater.normalizeRepoSlug(trimmed)
                if (slug == null) {
                  updateStatus = "Invalid repo format. Use owner/repo or https://github.com/owner/repo"
                } else {
                  githubRepoInput = slug
                  preferences.setGitHubRepo(slug)
                  updateStatus = "Saved repo: $slug. Ready for GitHub Releases!"
                }
              }
            },
            enabled = !isCheckingUpdate && !isDownloadingApk,
            modifier = Modifier.weight(1f),
          ) {
            Text("Save Repo")
          }

          Button(
            onClick = {
              val slug = GitHubUpdater.normalizeRepoSlug(githubRepoInput)
              if (slug == null) {
                updateStatus = "Enter a valid GitHub repo (owner/repo) first."
                return@Button
              }
              githubRepoInput = slug
              preferences.setGitHubRepo(slug)
              scope.launch {
                isCheckingUpdate = true
                updateStatus = "Checking latest GitHub release for $slug..."
                GitHubUpdater.checkLatestRelease(slug, BuildConfig.VERSION_NAME)
                  .onSuccess { info ->
                    updateInfo = info
                    onUpdateStateChanged(info, downloadedApk)
                    if (!info.isUpdateAvailable) {
                      updateStatus = "You are up to date (v${BuildConfig.VERSION_NAME}, latest: ${info.tagName})."
                    } else {
                      updateStatus = "New update found: ${info.tagName} (${info.releaseName})"
                      if (autoDownloadUpdates && info.apkDownloadUrl != null) {
                        startApkDownload(info)
                      }
                    }
                  }
                  .onFailure { err ->
                    updateStatus = err.message ?: "Update check failed."
                  }
                isCheckingUpdate = false
              }
            },
            enabled = !isCheckingUpdate && !isDownloadingApk && githubRepoInput.isNotBlank(),
            modifier = Modifier.weight(1f),
          ) {
            Text(if (isCheckingUpdate) "Checking..." else "Check Update")
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text("Auto-check on app launch", style = MaterialTheme.typography.bodySmall)
          Switch(
            checked = autoCheckUpdates,
            onCheckedChange = {
              autoCheckUpdates = it
              preferences.setAutoCheckUpdates(it)
            },
          )
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text("Auto-download APK when released", style = MaterialTheme.typography.bodySmall)
          Switch(
            checked = autoDownloadUpdates,
            onCheckedChange = {
              autoDownloadUpdates = it
              preferences.setAutoDownloadUpdates(it)
            },
          )
        }

        if (isDownloadingApk) {
          LinearProgressIndicator(
            progress = { (downloadProgress / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
          )
        }

        Text(updateStatus, style = MaterialTheme.typography.bodySmall)

        updateInfo?.takeIf { it.isUpdateAvailable }?.let { info ->
          Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Text(
                "Release ${info.tagName} Available",
                style = MaterialTheme.typography.titleSmall,
              )
              Text(
                info.releaseNotes.take(280),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              if (info.apkSizeBytes > 0L) {
                Text(
                  "APK: ${info.apkName} (${String.format("%.1f", info.apkSizeBytes / (1024f * 1024f))} MB)",
                  style = MaterialTheme.typography.bodySmall,
                )
              }
              if (!GitHubUpdater.canInstallPackages(context)) {
                OutlinedButton(
                  onClick = { GitHubUpdater.openInstallPermissionSettings(context) },
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Text("Allow Install Unknown Apps (Required Once)")
                }
              }
              val readyFile = downloadedApk
              if (readyFile != null && readyFile.exists()) {
                Button(
                  onClick = {
                    if (!GitHubUpdater.canInstallPackages(context)) {
                      GitHubUpdater.openInstallPermissionSettings(context)
                    } else {
                      GitHubUpdater.launchApkInstaller(context, readyFile)
                        .onFailure { err -> updateStatus = "Install error: ${err.message}" }
                    }
                  },
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Text("Install Update (${info.tagName})")
                }
              } else if (info.apkDownloadUrl != null) {
                Button(
                  onClick = { startApkDownload(info) },
                  enabled = !isDownloadingApk,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Icon(Icons.Default.Download, contentDescription = null)
                  Spacer(Modifier.width(6.dp))
                  Text(if (isDownloadingApk) "Downloading $downloadProgress%..." else "Download & Install APK")
                }
              } else {
                OutlinedButton(
                  onClick = { MediaHelper.openUrlInBrowser(context, info.htmlUrl) },
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Text("Open Release on GitHub")
                }
              }
            }
          }
        }
      }
    }

    // 2. Gemini API Key Card
    Card(modifier = Modifier.fillMaxWidth()) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Standalone Gemini API Key", style = MaterialTheme.typography.titleMedium)
        Text(
          "Calls Gemini directly from this phone (no backend server required). Get a key from Google AI Studio.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
          value = apiKeyInput,
          onValueChange = { apiKeyInput = it },
          label = { Text("GEMINI_API_KEY") },
          visualTransformation = PasswordVisualTransformation(),
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = {
              preferences.setGeminiApiKey(apiKeyInput)
              keyStatus = "Saved key: ${AppPreferences.maskApiKey(apiKeyInput)}"
            },
            modifier = Modifier.weight(1f),
          ) {
            Text("Save Key")
          }

          Button(
            onClick = {
              preferences.setGeminiApiKey(apiKeyInput)
              scope.launch {
                isTestingKey = true
                keyStatus = "Testing Gemini API..."
                val res = gemini.testApiKey(apiKeyInput)
                keyStatus =
                  res.fold(
                    onSuccess = { "$it (${AppPreferences.maskApiKey(apiKeyInput)})" },
                    onFailure = { "Test failed: ${it.message}" },
                  )
                isTestingKey = false
              }
            },
            enabled = !isTestingKey && apiKeyInput.isNotBlank(),
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Default.Check, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text(if (isTestingKey) "Testing..." else "Test Key")
          }
        }

        Text(keyStatus, style = MaterialTheme.typography.bodySmall)
        Text(
          "Models: ${GeminiRestClient.MODEL_SCRIPT}, ${GeminiRestClient.MODEL_VIDEO} " +
            "(100% cloud generation — light on phone CPU/RAM)",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    // 3. Optional Extra AI Script Provider
    Card(modifier = Modifier.fillMaxWidth()) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("AI Script & Growth Text Provider", style = MaterialTheme.typography.titleMedium)
        Text(
          "Use Gemini (default) or optionally use OpenAI / OpenRouter / DeepSeek for scripts, SEO, and comment replies.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          AiTextProvider.entries.forEach { p ->
            FilterChip(
              selected = selectedProvider == p,
              onClick = {
                selectedProvider = p
                preferences.setTextProvider(p)
                extraProviderKey = preferences.getProviderApiKey(p)
                providerStatus = "Active text provider: ${p.label}"
              },
              label = { Text(p.label) },
            )
          }
        }
        if (selectedProvider != AiTextProvider.GEMINI) {
          OutlinedTextField(
            value = extraProviderKey,
            onValueChange = { extraProviderKey = it },
            label = { Text("${selectedProvider.label} API Key") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
        }
        OutlinedTextField(
          value = customTextModel,
          onValueChange = { customTextModel = it },
          label = { Text("Model Override (Opt, default: ${selectedProvider.defaultModel})") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(
          onClick = {
            if (selectedProvider != AiTextProvider.GEMINI) {
              preferences.setProviderApiKey(selectedProvider, extraProviderKey)
            }
            preferences.setCustomTextModel(customTextModel)
            providerStatus = "Saved ${selectedProvider.label} script settings."
          },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("Save Text Provider Settings")
        }
        if (providerStatus.isNotEmpty()) {
          Text(providerStatus, style = MaterialTheme.typography.bodySmall)
        }
      }
    }

    // 4. Channel Strategy & Brand Profile
    Card(modifier = Modifier.fillMaxWidth()) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Channel Brand & Strategy Profile", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
          value = brandLabelInput,
          onValueChange = { brandLabelInput = it },
          label = { Text("Cover PNG Brand Stamp (e.g. LOST RELICS)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = nicheInput,
          onValueChange = { nicheInput = it },
          label = { Text("Channel Niche (e.g. Ancient Mysteries, AI Tools)") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = audienceInput,
          onValueChange = { audienceInput = it },
          label = { Text("Target Audience") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = blockedInput,
          onValueChange = { blockedInput = it },
          label = { Text("Blocked / Avoid Topics") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(
          onClick = {
            preferences.setBrandLabel(brandLabelInput)
            preferences.setChannelNiche(nicheInput)
            preferences.setTargetAudience(audienceInput)
            preferences.setBlockedTopics(blockedInput)
            strategyStatus = "Saved Brand Stamp & Channel Strategy."
          },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("Save Brand & Strategy")
        }
        if (strategyStatus.isNotEmpty()) {
          Text(strategyStatus, style = MaterialTheme.typography.bodySmall)
        }
      }
    }

    // 5. YouTube Data API v3 Card
    Card(modifier = Modifier.fillMaxWidth()) {
      Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("YouTube Data API v3 (On-Device)", style = MaterialTheme.typography.titleMedium)
        Text(
          "Connect Desktop OAuth client_secrets.json for uploads, comments, and channel stats (or add a YouTube Public API Key below for Outlier Radar scans).",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        OutlinedTextField(
          value = ytPublicKeyInput,
          onValueChange = { ytPublicKeyInput = it },
          label = { Text("YouTube Public Data API Key (Opt for Outlier Radar)") },
          visualTransformation = PasswordVisualTransformation(),
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(
          onClick = {
            preferences.setYouTubePublicApiKey(ytPublicKeyInput)
            ytMessage = "Saved YouTube Public API Key."
          },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("Save YouTube API Key")
        }

        Text(
          "OAuth JSON: ${if (ytStatus.hasClientSecrets) "Saved" else "Not configured"}",
          style = MaterialTheme.typography.bodySmall,
        )
        Text(
          if (ytStatus.isAuthorized) {
            "YouTube Account: Connected${ytStatus.channelTitle?.let { " ($it)" } ?: ""}"
          } else {
            "YouTube Account: Not connected"
          },
          style = MaterialTheme.typography.bodySmall,
        )

        OutlinedButton(
          onClick = { secretsFilePicker.launch("*/*") },
          enabled = !isConnectingYt,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Icon(Icons.Default.FileOpen, contentDescription = null)
          Spacer(Modifier.width(6.dp))
          Text("Pick client_secrets.json")
        }

        OutlinedTextField(
          value = secretsJsonInput,
          onValueChange = { secretsJsonInput = it },
          label = { Text("Or paste client_secrets.json content") },
          minLines = 3,
          maxLines = 6,
          modifier = Modifier.fillMaxWidth(),
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = {
              try {
                youTubeClient.saveClientSecrets(secretsJsonInput)
                secretsJsonInput = ""
                ytStatus = youTubeClient.getStatus()
                ytMessage = "Saved OAuth JSON on device."
              } catch (e: Exception) {
                ytMessage = "Invalid OAuth JSON: ${e.message}"
              }
            },
            enabled = !isConnectingYt && secretsJsonInput.isNotBlank(),
            modifier = Modifier.weight(1f),
          ) {
            Text("Save JSON")
          }

          Button(
            onClick = {
              scope.launch {
                isConnectingYt = true
                ytMessage = "Opening Google sign-in in browser..."
                val res = youTubeClient.connectYouTubeAccount(context)
                ytStatus = youTubeClient.getStatus()
                ytMessage =
                  res.fold(
                    onSuccess = { channel -> "Connected to YouTube channel: $channel" },
                    onFailure = { err -> "Connect failed: ${err.message}" },
                  )
                isConnectingYt = false
              }
            },
            enabled = !isConnectingYt && ytStatus.hasClientSecrets,
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Default.Link, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text(if (isConnectingYt) "Waiting..." else "Connect")
          }
        }

        if (ytStatus.isAuthorized) {
          OutlinedButton(
            onClick = {
              preferences.clearYouTubeAuth()
              ytStatus = youTubeClient.getStatus()
              ytMessage = "Disconnected YouTube account."
            },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Default.LinkOff, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Disconnect YouTube")
          }
        }

        if (ytMessage.isNotEmpty()) {
          Text(ytMessage, style = MaterialTheme.typography.bodySmall)
        }
      }
    }

    Spacer(Modifier.height(4.dp))
    Text(
      "AI Shorts Studio v${BuildConfig.VERSION_NAME} (Standalone Online)",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}
