package com.aishorts.studio.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.aishorts.studio.network.DiscoveredMetaAccount
import com.aishorts.studio.network.GeminiRestClient
import com.aishorts.studio.network.MetaSocialClient
import com.aishorts.studio.network.YouTubeClient
import com.aishorts.studio.ui.components.ExpandableSectionCard
import com.aishorts.studio.ui.components.StatusPill
import com.aishorts.studio.ui.components.StudioCard
import com.aishorts.studio.util.GitHubUpdater
import com.aishorts.studio.util.MediaHelper
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun SettingsScreen(
  preferences: AppPreferences,
  gemini: GeminiRestClient,
  youTubeClient: YouTubeClient,
  metaSocialClient: MetaSocialClient = MetaSocialClient(preferences),
  pendingUpdateInfo: AppUpdateInfo? = null,
  pendingApkFile: File? = null,
  onUpdateStateChanged: (AppUpdateInfo?, File?) -> Unit = { _, _ -> },
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()

  var apiKeyInput by remember { mutableStateOf(preferences.getGeminiApiKey()) }
  var keyStatus by remember {
    mutableStateOf(
      if (preferences.getGeminiApiKey().isNotEmpty()) {
        "Saved (${AppPreferences.maskApiKey(preferences.getGeminiApiKey())})"
      } else {
        "No key configured"
      }
    )
  }
  var isTestingKey by remember { mutableStateOf(false) }

  var githubRepoInput by remember { mutableStateOf(preferences.getGitHubRepo()) }
  var autoCheckUpdates by remember { mutableStateOf(preferences.isAutoCheckUpdates()) }
  var autoDownloadUpdates by remember { mutableStateOf(preferences.isAutoDownloadUpdates()) }
  var isCheckingUpdate by remember { mutableStateOf(false) }
  var isDownloadingApk by remember { mutableStateOf(false) }
  var downloadProgress by remember { mutableIntStateOf(0) }
  var updateInfo by remember { mutableStateOf(pendingUpdateInfo) }
  var downloadedApk by remember { mutableStateOf(pendingApkFile) }
  var updateStatus by remember { mutableStateOf("") }

  var ytStatus by remember { mutableStateOf(youTubeClient.getStatus()) }
  var showPasteSecrets by remember { mutableStateOf(false) }
  var secretsJsonInput by remember { mutableStateOf("") }
  var ytMessage by remember { mutableStateOf("") }
  var isConnectingYt by remember { mutableStateOf(false) }
  var brandLabelInput by remember { mutableStateOf(preferences.getBrandLabel()) }

  var selectedProvider by remember { mutableStateOf(preferences.getTextProvider()) }
  var extraProviderKey by remember { mutableStateOf(preferences.getProviderApiKey(selectedProvider)) }
  var customTextModel by remember { mutableStateOf(preferences.getCustomTextModel()) }
  var ytPublicKeyInput by remember { mutableStateOf(preferences.getYouTubePublicApiKey()) }
  var advancedStatus by remember { mutableStateOf("") }

  var nicheInput by remember { mutableStateOf(preferences.getChannelNiche()) }
  var audienceInput by remember { mutableStateOf(preferences.getTargetAudience()) }
  var blockedInput by remember { mutableStateOf(preferences.getBlockedTopics()) }

  var fbPageIdInput by remember { mutableStateOf(preferences.getFacebookPageId()) }
  var fbTokenInput by remember { mutableStateOf(preferences.getFacebookPageAccessToken()) }
  var autoFbEnabled by remember { mutableStateOf(preferences.isAutoUploadFacebook()) }
  var igUserIdInput by remember { mutableStateOf(preferences.getInstagramUserId()) }
  var igTokenInput by remember { mutableStateOf(preferences.getInstagramAccessToken()) }
  var autoIgEnabled by remember { mutableStateOf(preferences.isAutoUploadInstagram()) }
  var isTestingMeta by remember { mutableStateOf(false) }
  var isFetchingMetaPages by remember { mutableStateOf(false) }
  var discoveredMetaPages by remember { mutableStateOf<List<DiscoveredMetaAccount>>(emptyList()) }
  var metaStatusMsg by remember { mutableStateOf("") }

  val secretsFilePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
      if (uri != null) {
        scope.launch {
          MediaHelper.readTextFromUri(context, uri)
            .onSuccess { content ->
              runCatching {
                youTubeClient.saveClientSecrets(content)
                ytStatus = youTubeClient.getStatus()
                ytMessage = "Imported client_secrets.json! Tap Connect."
              }.onFailure { err -> ytMessage = "Invalid OAuth JSON: ${err.message}" }
            }
            .onFailure { err -> ytMessage = "Failed to read file: ${err.message}" }
        }
      }
    }

  val startApkDownload: (AppUpdateInfo) -> Unit = { info ->
    val dlUrl = info.apkDownloadUrl
    if (dlUrl == null) {
      updateStatus = "Release ${info.tagName} has no .apk asset."
    } else {
      scope.launch {
        isDownloadingApk = true
        downloadProgress = 0
        updateStatus = "Downloading ${info.apkName ?: "update.apk"}..."
        GitHubUpdater.downloadApk(
          context = context,
          downloadUrl = dlUrl,
          fileName = info.apkName,
          expectedSha256 = info.apkSha256,
          onProgress = { pct -> downloadProgress = pct },
        ).onSuccess { file ->
          downloadedApk = file
          onUpdateStateChanged(info, file)
          updateStatus = "Verified (SHA-256 & signing cert) ${info.tagName}. Ready to install!"
          if (GitHubUpdater.canInstallPackages(context)) {
            GitHubUpdater.launchApkInstaller(context, file).onFailure { err ->
              updateStatus = err.message ?: "Installer error."
            }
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
        .padding(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    // Clean Connection Status Header Pills
    Row(
      modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      StatusPill(
        text = if (preferences.getGeminiApiKey().isNotEmpty()) "Gemini Ready" else "Gemini Needed",
        positive = preferences.getGeminiApiKey().isNotEmpty(),
      )
      StatusPill(
        text = if (ytStatus.isAuthorized) "YouTube: ${ytStatus.channelTitle ?: "OK"}" else "YouTube Offline",
        positive = if (ytStatus.isAuthorized) true else null,
      )
      StatusPill(text = "v${BuildConfig.VERSION_NAME}")
    }

    // 1. Primary AI API Key
    StudioCard(highlighted = true) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Text("Gemini Cloud API Key", style = MaterialTheme.typography.titleMedium)
      }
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
            keyStatus = "Saved (${AppPreferences.maskApiKey(apiKeyInput)})"
          },
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.weight(1f),
        ) {
          Text("Save")
        }
        Button(
          onClick = {
            preferences.setGeminiApiKey(apiKeyInput)
            scope.launch {
              isTestingKey = true
              keyStatus = "Testing..."
              val res = gemini.testApiKey(apiKeyInput)
              keyStatus =
                res.fold(
                  onSuccess = { summary -> "Verified (${AppPreferences.maskApiKey(apiKeyInput)}): $summary" },
                  onFailure = { "Error: ${it.message}" },
                )
              isTestingKey = false
            }
          },
          enabled = !isTestingKey && apiKeyInput.isNotBlank(),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text(if (isTestingKey) "Testing..." else "Verify")
        }
      }
      Text(
        keyStatus,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          "Auto-Switch Active: ${GeminiRestClient.getActiveModelStatus()}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.secondary,
          modifier = Modifier.weight(1f),
        )
        TextButton(
          onClick = {
            GeminiRestClient.resetStickyModels()
            keyStatus = "Reset Gemini models to defaults."
          },
        ) {
          Text("Reset")
        }
      }
    }

    // 2. YouTube Channel & Brand (Clean Collapsible Section)
    ExpandableSectionCard(
      title = "YouTube & Brand Stamp",
      subtitle = ytStatus.channelTitle ?: if (ytStatus.hasClientSecrets) "OAuth ready to connect" else "Connect for direct uploads",
      icon = Icons.Default.CloudUpload,
      initiallyExpanded = !ytStatus.isAuthorized,
      badge = {
        StatusPill(
          text = if (ytStatus.isAuthorized) "Connected" else "Setup",
          positive = if (ytStatus.isAuthorized) true else null,
        )
      },
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        OutlinedTextField(
          value = brandLabelInput,
          onValueChange = { brandLabelInput = it },
          label = { Text("Cover Brand Stamp") },
          singleLine = true,
          modifier = Modifier.weight(1f),
        )
        OutlinedButton(
          onClick = {
            preferences.setBrandLabel(brandLabelInput)
            ytMessage = "Saved brand stamp."
          },
          shape = RoundedCornerShape(12.dp),
        ) {
          Text("Save")
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedButton(
          onClick = { secretsFilePicker.launch("*/*") },
          enabled = !isConnectingYt,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("OAuth JSON")
        }
        Button(
          onClick = {
            scope.launch {
              isConnectingYt = true
              ytMessage = "Opening Google sign-in..."
              val res = youTubeClient.connectYouTubeAccount(context)
              ytStatus = youTubeClient.getStatus()
              ytMessage =
                res.fold(
                  onSuccess = { channel -> "Connected: $channel" },
                  onFailure = { err -> "Failed: ${err.message}" },
                )
              isConnectingYt = false
            }
          },
          enabled = !isConnectingYt && ytStatus.hasClientSecrets,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.weight(1f),
        ) {
          Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text(if (isConnectingYt) "..." else "Connect")
        }
      }

      TextButton(onClick = { showPasteSecrets = !showPasteSecrets }) {
        Text(if (showPasteSecrets) "Hide Manual JSON Paste" else "Or Paste OAuth JSON Manually")
      }

      AnimatedVisibility(visible = showPasteSecrets) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          OutlinedTextField(
            value = secretsJsonInput,
            onValueChange = { secretsJsonInput = it },
            label = { Text("client_secrets.json") },
            minLines = 3,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedButton(
            onClick = {
              runCatching {
                youTubeClient.saveClientSecrets(secretsJsonInput)
                secretsJsonInput = ""
                showPasteSecrets = false
                ytStatus = youTubeClient.getStatus()
                ytMessage = "Saved OAuth JSON."
              }.onFailure { err -> ytMessage = "Invalid JSON: ${err.message}" }
            },
            enabled = secretsJsonInput.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text("Save JSON")
          }
        }
      }

      if (ytStatus.isAuthorized) {
        OutlinedButton(
          onClick = {
            preferences.clearYouTubeAuth()
            ytStatus = youTubeClient.getStatus()
            ytMessage = "Disconnected YouTube."
          },
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Icon(Icons.Default.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(6.dp))
          Text("Disconnect YouTube")
        }
      }

      if (ytMessage.isNotEmpty()) {
        Text(ytMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
      }
    }

    // 2b. Facebook Page & Instagram Reels Auto-Upload (Meta Graph API v22.0)
    val fbReady = metaSocialClient.hasFacebookConfig()
    val igReady = metaSocialClient.hasInstagramConfig()
    val metaBadge =
      when {
        fbReady && igReady -> "FB + IG Ready"
        fbReady -> "FB Ready"
        igReady -> "IG Ready"
        else -> "Optional"
      }
    ExpandableSectionCard(
      title = "Facebook & Instagram",
      subtitle = "Auto-upload Reels & videos via Meta Graph API",
      icon = Icons.Default.Share,
      initiallyExpanded = false,
      badge = {
        StatusPill(text = metaBadge, positive = if (fbReady || igReady) true else null)
      },
    ) {
      Text(
        "Paste your Meta User Access Token (to auto-fetch Page ID + IG account below) or enter Page/IG tokens directly.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      OutlinedTextField(
        value = fbTokenInput,
        onValueChange = { fbTokenInput = it },
        label = { Text("Meta User Token or Page Access Token") },
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
      OutlinedButton(
        onClick = {
          val lookupToken = fbTokenInput.trim().ifBlank { igTokenInput.trim() }
          if (lookupToken.isBlank()) {
            metaStatusMsg = "Paste a Meta User Access Token in the token box above first."
            return@OutlinedButton
          }
          scope.launch {
            isFetchingMetaPages = true
            metaStatusMsg = "Fetching Facebook Pages & connected Instagram accounts..."
            metaSocialClient.fetchPagesAndIgAccounts(lookupToken)
              .onSuccess { pages ->
                discoveredMetaPages = pages
                if (pages.isEmpty()) {
                  metaStatusMsg =
                    "No Facebook Pages found on this token. Grant pages_show_list & select a Page."
                } else {
                  val first = pages.first()
                  fbPageIdInput = first.pageId
                  fbTokenInput = first.pageAccessToken
                  igUserIdInput = first.igUserId.orEmpty()
                  preferences.setFacebookPageId(first.pageId)
                  preferences.setFacebookPageAccessToken(first.pageAccessToken)
                  preferences.setInstagramUserId(first.igUserId.orEmpty())
                  autoFbEnabled = true
                  preferences.setAutoUploadFacebook(true)
                  if (!first.igUserId.isNullOrBlank()) {
                    autoIgEnabled = true
                    preferences.setAutoUploadInstagram(true)
                  }
                  val igSuffix =
                    first.igUsername?.let { " + IG @$it" }
                      ?: first.igUserId?.let { " + IG ($it)" }
                      ?: " (No IG Business linked)"
                  metaStatusMsg =
                    if (pages.size == 1) "Linked '${first.pageName}'$igSuffix!"
                    else "Found ${pages.size} Pages! Selected '${first.pageName}'$igSuffix."
                }
              }
              .onFailure { err ->
                metaStatusMsg = "Fetch error: ${err.message}"
              }
            isFetchingMetaPages = false
          }
        },
        enabled = !isFetchingMetaPages && !isTestingMeta,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text(if (isFetchingMetaPages) "Fetching Pages..." else "1-Tap Fetch My Pages & IG Accounts")
      }
      if (discoveredMetaPages.isNotEmpty()) {
        Text("Detected Pages (${discoveredMetaPages.size})", style = MaterialTheme.typography.labelSmall)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          discoveredMetaPages.forEach { page ->
            val label =
              if (!page.igUsername.isNullOrBlank()) "${page.pageName} (@${page.igUsername})"
              else page.pageName
            FilterChip(
              selected = fbPageIdInput == page.pageId,
              onClick = {
                fbPageIdInput = page.pageId
                fbTokenInput = page.pageAccessToken
                igUserIdInput = page.igUserId.orEmpty()
                preferences.setFacebookPageId(page.pageId)
                preferences.setFacebookPageAccessToken(page.pageAccessToken)
                preferences.setInstagramUserId(page.igUserId.orEmpty())
                autoFbEnabled = true
                preferences.setAutoUploadFacebook(true)
                if (!page.igUserId.isNullOrBlank()) {
                  autoIgEnabled = true
                  preferences.setAutoUploadInstagram(true)
                }
                metaStatusMsg = "Switched to '${page.pageName}'!"
              },
              label = { Text(label) },
            )
          }
        }
      }
      OutlinedTextField(
        value = fbPageIdInput,
        onValueChange = { fbPageIdInput = it },
        label = { Text("Facebook Page ID") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("Auto-Upload to Facebook Page", style = MaterialTheme.typography.bodyMedium)
        Switch(
          checked = autoFbEnabled,
          onCheckedChange = {
            autoFbEnabled = it
            preferences.setAutoUploadFacebook(it)
          },
        )
      }
      OutlinedTextField(
        value = igUserIdInput,
        onValueChange = { igUserIdInput = it },
        label = { Text("Instagram Business/Creator User ID") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
      OutlinedTextField(
        value = igTokenInput,
        onValueChange = { igTokenInput = it },
        label = { Text("Instagram Token (optional if reusing Page Token)") },
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("Auto-Upload to Instagram Reels", style = MaterialTheme.typography.bodyMedium)
        Switch(
          checked = autoIgEnabled,
          onCheckedChange = {
            autoIgEnabled = it
            preferences.setAutoUploadInstagram(it)
          },
        )
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedButton(
          onClick = {
            preferences.setFacebookPageId(fbPageIdInput)
            preferences.setFacebookPageAccessToken(fbTokenInput)
            preferences.setInstagramUserId(igUserIdInput)
            preferences.setInstagramAccessToken(igTokenInput)
            if (fbPageIdInput.isNotBlank() && fbTokenInput.isNotBlank()) {
              autoFbEnabled = true
              preferences.setAutoUploadFacebook(true)
            }
            if (igUserIdInput.isNotBlank() && (igTokenInput.isNotBlank() || fbTokenInput.isNotBlank())) {
              autoIgEnabled = true
              preferences.setAutoUploadInstagram(true)
            }
            metaStatusMsg = "Saved Facebook/Instagram settings!"
          },
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.weight(1f),
        ) {
          Text("Save")
        }
        Button(
          onClick = {
            preferences.setFacebookPageId(fbPageIdInput)
            preferences.setFacebookPageAccessToken(fbTokenInput)
            preferences.setInstagramUserId(igUserIdInput)
            preferences.setInstagramAccessToken(igTokenInput)
            scope.launch {
              isTestingMeta = true
              metaStatusMsg = "Verifying Meta accounts..."
              val msgs = mutableListOf<String>()
              if (fbPageIdInput.isNotBlank() && fbTokenInput.isNotBlank()) {
                metaSocialClient.verifyFacebookPage(fbPageIdInput, fbTokenInput)
                  .onSuccess {
                    autoFbEnabled = true
                    preferences.setAutoUploadFacebook(true)
                    msgs.add(it)
                  }
                  .onFailure { msgs.add("FB Error: ${it.message}") }
              }
              val effIgToken = igTokenInput.trim().ifBlank { fbTokenInput.trim() }
              if (igUserIdInput.isNotBlank() && effIgToken.isNotBlank()) {
                metaSocialClient.verifyInstagramAccount(igUserIdInput, effIgToken)
                  .onSuccess {
                    autoIgEnabled = true
                    preferences.setAutoUploadInstagram(true)
                    msgs.add(it)
                  }
                  .onFailure { msgs.add("IG Error: ${it.message}") }
              }
              metaStatusMsg =
                if (msgs.isEmpty()) "Enter Facebook Page ID or Instagram User ID first."
                else msgs.joinToString("\n")
              isTestingMeta = false
            }
          },
          enabled = !isTestingMeta,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.weight(1f),
        ) {
          Text(if (isTestingMeta) "Checking..." else "Verify FB / IG")
        }
      }
      if (metaStatusMsg.isNotEmpty()) {
        Text(metaStatusMsg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
      }
    }

    // 3. GitHub Auto-Update (Clean Collapsible Section)
    ExpandableSectionCard(
      title = "App Auto-Update",
      subtitle = githubRepoInput.ifBlank { "Set GitHub repo" },
      icon = Icons.Default.SystemUpdate,
      initiallyExpanded = updateInfo?.isUpdateAvailable == true,
      badge = {
        val avail = updateInfo?.isUpdateAvailable == true
        StatusPill(
          text = if (avail) updateInfo!!.tagName else "v${BuildConfig.VERSION_NAME}",
          positive = if (avail) true else null,
        )
      },
    ) {
      OutlinedTextField(
        value = githubRepoInput,
        onValueChange = { githubRepoInput = it },
        label = { Text("GitHub Repo (owner/repo)") },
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
              updateStatus = "Cleared repo."
            } else {
              val slug = GitHubUpdater.normalizeRepoSlug(trimmed)
              if (slug == null) {
                updateStatus = "Invalid format (use owner/repo)."
              } else {
                githubRepoInput = slug
                preferences.setGitHubRepo(slug)
                updateStatus = "Saved $slug."
              }
            }
          },
          enabled = !isCheckingUpdate && !isDownloadingApk,
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.weight(1f),
        ) {
          Text("Save")
        }
        Button(
          onClick = {
            val slug = GitHubUpdater.normalizeRepoSlug(githubRepoInput)
            if (slug == null) {
              updateStatus = "Enter valid owner/repo."
              return@Button
            }
            githubRepoInput = slug
            preferences.setGitHubRepo(slug)
            scope.launch {
              isCheckingUpdate = true
              updateStatus = "Checking GitHub Releases..."
              GitHubUpdater.checkLatestRelease(slug, BuildConfig.VERSION_NAME)
                .onSuccess { info ->
                  updateInfo = info
                  onUpdateStateChanged(info, downloadedApk)
                  if (!info.isUpdateAvailable) {
                    updateStatus = "Up to date (latest: ${info.tagName})."
                  } else {
                    updateStatus = "Found ${info.tagName}!"
                    if (autoDownloadUpdates && info.apkDownloadUrl != null) {
                      startApkDownload(info)
                    }
                  }
                }
                .onFailure { err -> updateStatus = err.message ?: "Check failed." }
              isCheckingUpdate = false
            }
          },
          enabled = !isCheckingUpdate && !isDownloadingApk && githubRepoInput.isNotBlank(),
          shape = RoundedCornerShape(12.dp),
          modifier = Modifier.weight(1f),
        ) {
          Text(if (isCheckingUpdate) "Checking..." else "Check Now")
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text("Auto-check on launch", style = MaterialTheme.typography.bodySmall)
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
        Text("Auto-download APK updates", style = MaterialTheme.typography.bodySmall)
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

      if (updateStatus.isNotEmpty()) {
        Text(updateStatus, style = MaterialTheme.typography.bodySmall)
      }

      updateInfo?.takeIf { it.isUpdateAvailable }?.let { info ->
        if (!GitHubUpdater.canInstallPackages(context)) {
          OutlinedButton(
            onClick = { GitHubUpdater.openInstallPermissionSettings(context) },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text("Allow Install Unknown Apps")
          }
        }
        val readyFile = downloadedApk
        if (readyFile != null && readyFile.exists()) {
          Button(
            onClick = {
              if (!GitHubUpdater.canInstallPackages(context)) {
                GitHubUpdater.openInstallPermissionSettings(context)
              } else {
                GitHubUpdater.launchApkInstaller(context, readyFile).onFailure { err ->
                  updateStatus = err.message ?: "Install failed."
                }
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
            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (isDownloadingApk) "$downloadProgress%..." else "Download ${info.tagName}")
          }
        } else {
          OutlinedButton(
            onClick = { MediaHelper.openUrlInBrowser(context, info.htmlUrl) },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text("Open GitHub Release")
          }
        }
      }
    }

    // 4. Optional Strategy & Advanced AI Providers (collapsed cleanly by default)
    ExpandableSectionCard(
      title = "Advanced AI & Channel Strategy",
      subtitle = "Optional OpenAI/OpenRouter/DeepSeek, Niche & Public YT Key",
      icon = Icons.Default.Tune,
      initiallyExpanded = false,
    ) {
      Text("Script AI Provider", style = MaterialTheme.typography.titleSmall)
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
            },
            label = { Text(p.label) },
          )
        }
      }

      if (selectedProvider != AiTextProvider.GEMINI) {
        OutlinedTextField(
          value = extraProviderKey,
          onValueChange = { extraProviderKey = it },
          label = { Text("${selectedProvider.label} Key") },
          visualTransformation = PasswordVisualTransformation(),
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }

      OutlinedTextField(
        value = customTextModel,
        onValueChange = { customTextModel = it },
        label = { Text("Model Override (Default: ${selectedProvider.defaultModel})") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )

      OutlinedTextField(
        value = ytPublicKeyInput,
        onValueChange = { ytPublicKeyInput = it },
        label = { Text("YouTube Public API Key (Opt for Outliers)") },
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )

      OutlinedTextField(
        value = nicheInput,
        onValueChange = { nicheInput = it },
        label = { Text("Channel Niche") },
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
        label = { Text("Avoid Topics") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )

      Button(
        onClick = {
          if (selectedProvider != AiTextProvider.GEMINI) {
            preferences.setProviderApiKey(selectedProvider, extraProviderKey)
          }
          preferences.setCustomTextModel(customTextModel)
          preferences.setYouTubePublicApiKey(ytPublicKeyInput)
          preferences.setChannelNiche(nicheInput)
          preferences.setTargetAudience(audienceInput)
          preferences.setBlockedTopics(blockedInput)
          advancedStatus = "Saved advanced provider & channel settings."
        },
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Save Advanced Settings")
      }
      if (advancedStatus.isNotEmpty()) {
        Text(
          advancedStatus,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.secondary,
        )
      }
    }

    // 5. Render Cache & Storage Cleanup
    val longJobsDir = remember { File(context.cacheDir, "long_jobs") }
    var cacheRefreshTick by remember { mutableIntStateOf(0) }
    val (cachedFileCount, cachedBytes) =
      remember(cacheRefreshTick) {
        if (!longJobsDir.exists()) 0 to 0L
        else {
          val files = longJobsDir.walkTopDown().filter { it.isFile }.toList()
          files.size to files.sumOf { it.length() }
        }
      }
    val cachedMb = String.format("%.1f MB", cachedBytes / (1024.0 * 1024.0))

    StudioCard {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Chapter Render Cache", style = MaterialTheme.typography.titleSmall)
          Text(
            if (cachedFileCount == 0) "No paused chapter files stored"
            else "$cachedFileCount cached chapter file(s) • $cachedMb",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        OutlinedButton(
          onClick = {
            longJobsDir.deleteRecursively()
            cacheRefreshTick++
          },
          enabled = cachedFileCount > 0,
          shape = RoundedCornerShape(12.dp),
        ) {
          Text("Clear Cache")
        }
      }
    }
  }
}
