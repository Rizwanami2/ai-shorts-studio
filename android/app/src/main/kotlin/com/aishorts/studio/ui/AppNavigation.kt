package com.aishorts.studio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.aishorts.studio.BuildConfig
import com.aishorts.studio.data.AppPreferences
import com.aishorts.studio.data.LocalShortsStore
import com.aishorts.studio.network.AiTextClient
import com.aishorts.studio.network.AppUpdateInfo
import com.aishorts.studio.network.GeminiRestClient
import com.aishorts.studio.network.MetaSocialClient
import com.aishorts.studio.network.YouTubeClient
import com.aishorts.studio.ui.components.StatusPill
import com.aishorts.studio.ui.screens.GrowthScreen
import com.aishorts.studio.ui.screens.LibraryScreen
import com.aishorts.studio.ui.screens.SettingsScreen
import com.aishorts.studio.ui.screens.StudioScreen
import com.aishorts.studio.util.GitHubUpdater
import com.aishorts.studio.util.MediaHelper
import java.io.File

private enum class AppTab(val label: String) {
  STUDIO("Create"),
  GROWTH("Growth"),
  LIBRARY("Library"),
  SETTINGS("Settings"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNavigation() {
  val context = LocalContext.current
  val preferences = remember { AppPreferences(context) }
  val store = remember { LocalShortsStore(context) }
  val gemini = remember { GeminiRestClient() }
  val aiText = remember { AiTextClient(preferences, gemini) }
  val youTubeClient = remember { YouTubeClient(preferences) }
  val metaSocialClient = remember { MetaSocialClient(preferences) }

  var currentTab by remember { mutableStateOf(AppTab.STUDIO) }
  var selectedVideoId by remember { mutableStateOf<String?>(null) }
  var pendingStudioTopic by remember { mutableStateOf<String?>(null) }

  var startupUpdateInfo by remember { mutableStateOf<AppUpdateInfo?>(null) }
  var startupApkFile by remember { mutableStateOf<File?>(null) }
  var startupUpdateError by remember { mutableStateOf<String?>(null) }
  var showUpdateDialog by remember { mutableStateOf(false) }

  LaunchedEffect(Unit) {
    val repo = preferences.getGitHubRepo()
    if (repo.isNotBlank() && preferences.isAutoCheckUpdates()) {
      GitHubUpdater.checkLatestRelease(repo, BuildConfig.VERSION_NAME).onSuccess { info ->
        if (info.isUpdateAvailable) {
          startupUpdateInfo = info
          if (preferences.isAutoDownloadUpdates() && info.apkDownloadUrl != null) {
            GitHubUpdater.downloadApk(
              context = context,
              downloadUrl = info.apkDownloadUrl,
              fileName = info.apkName,
              expectedSha256 = info.apkSha256,
              onProgress = {},
            ).onSuccess { apkFile ->
              startupApkFile = apkFile
            }.onFailure { err ->
              startupUpdateError = err.message
            }
          }
          showUpdateDialog = true
        }
      }
    }
  }

  Scaffold(
    containerColor = MaterialTheme.colorScheme.background,
    topBar = {
      TopAppBar(
        colors =
          TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.onBackground,
          ),
        title = {
          Row(
            modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text =
                when (currentTab) {
                  AppTab.STUDIO -> "AI Shorts Studio"
                  AppTab.GROWTH -> "Growth"
                  AppTab.LIBRARY -> "Library"
                  AppTab.SETTINGS -> "Settings"
                },
              style = MaterialTheme.typography.headlineSmall,
            )
            StatusPill(
              text =
                if (startupUpdateInfo?.isUpdateAvailable == true) startupUpdateInfo!!.tagName
                else "Cloud",
              positive = true,
            )
          }
        },
      )
    },
    bottomBar = {
      NavigationBar(
        containerColor = MaterialTheme.colorScheme.surface,
      ) {
        val navColors =
          NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.primary,
            selectedTextColor = MaterialTheme.colorScheme.primary,
            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        NavigationBarItem(
          selected = currentTab == AppTab.STUDIO,
          onClick = { currentTab = AppTab.STUDIO },
          colors = navColors,
          icon = { Icon(Icons.Default.AutoAwesome, contentDescription = null) },
          label = { Text(AppTab.STUDIO.label) },
        )
        NavigationBarItem(
          selected = currentTab == AppTab.GROWTH,
          onClick = { currentTab = AppTab.GROWTH },
          colors = navColors,
          icon = { Icon(Icons.AutoMirrored.Filled.TrendingUp, contentDescription = null) },
          label = { Text(AppTab.GROWTH.label) },
        )
        NavigationBarItem(
          selected = currentTab == AppTab.LIBRARY,
          onClick = { currentTab = AppTab.LIBRARY },
          colors = navColors,
          icon = { Icon(Icons.Default.VideoLibrary, contentDescription = null) },
          label = { Text(AppTab.LIBRARY.label) },
        )
        NavigationBarItem(
          selected = currentTab == AppTab.SETTINGS,
          onClick = { currentTab = AppTab.SETTINGS },
          colors = navColors,
          icon = { Icon(Icons.Default.Settings, contentDescription = null) },
          label = { Text(AppTab.SETTINGS.label) },
        )
      }
    },
  ) { innerPadding ->
    Box(modifier = Modifier.padding(innerPadding)) {
      when (currentTab) {
        AppTab.STUDIO ->
          StudioScreen(
            preferences = preferences,
            store = store,
            gemini = gemini,
            aiText = aiText,
            youTubeClient = youTubeClient,
            metaSocialClient = metaSocialClient,
            initialTopic = pendingStudioTopic,
            onTopicConsumed = { pendingStudioTopic = null },
            onOpenSettings = { currentTab = AppTab.SETTINGS },
            onVideoGenerated = { video ->
              selectedVideoId = video.id
              currentTab = AppTab.LIBRARY
            },
          )
        AppTab.GROWTH ->
          GrowthScreen(
            preferences = preferences,
            store = store,
            youTubeClient = youTubeClient,
            aiText = aiText,
            onUseTopicInStudio = { topicText ->
              pendingStudioTopic = topicText
              currentTab = AppTab.STUDIO
            },
            onOpenSettings = { currentTab = AppTab.SETTINGS },
          )
        AppTab.LIBRARY ->
          LibraryScreen(
            preferences = preferences,
            store = store,
            gemini = gemini,
            aiText = aiText,
            youTubeClient = youTubeClient,
            metaSocialClient = metaSocialClient,
            initialSelectedId = selectedVideoId,
          )
        AppTab.SETTINGS ->
          SettingsScreen(
            preferences = preferences,
            gemini = gemini,
            youTubeClient = youTubeClient,
            metaSocialClient = metaSocialClient,
            pendingUpdateInfo = startupUpdateInfo,
            pendingApkFile = startupApkFile,
            onUpdateStateChanged = { info, apk ->
              startupUpdateInfo = info
              startupApkFile = apk
            },
          )
      }
    }
  }

  val update = startupUpdateInfo
  if (showUpdateDialog && update != null) {
    val readyFile = startupApkFile
    AlertDialog(
      onDismissRequest = { showUpdateDialog = false },
      title = {
        Text(
          if (readyFile != null && readyFile.exists()) "Update Ready (${update.tagName})"
          else "Update Available (${update.tagName})"
        )
      },
      text = {
        Column {
          Text(
            "A new version (${update.tagName}) was published to ${update.repoSlug}.",
            style = MaterialTheme.typography.bodyMedium,
          )
          Spacer(Modifier.height(8.dp))
          Text(
            update.releaseNotes.take(300),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          startupUpdateError?.let { errMsg ->
            Spacer(Modifier.height(8.dp))
            Text(
              errMsg,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.error,
            )
          }
        }
      },
      confirmButton = {
        if (readyFile != null && readyFile.exists()) {
          Button(
            onClick = {
              showUpdateDialog = false
              if (!GitHubUpdater.canInstallPackages(context)) {
                GitHubUpdater.openInstallPermissionSettings(context)
                currentTab = AppTab.SETTINGS
              } else {
                GitHubUpdater.launchApkInstaller(context, readyFile).onFailure { err ->
                  startupUpdateError = err.message
                  currentTab = AppTab.SETTINGS
                }
              }
            }
          ) {
            Text("Install Now")
          }
        } else {
          Button(
            onClick = {
              showUpdateDialog = false
              if (update.apkDownloadUrl != null) {
                currentTab = AppTab.SETTINGS
              } else {
                MediaHelper.openUrlInBrowser(context, update.htmlUrl)
              }
            }
          ) {
            Text(if (update.apkDownloadUrl != null) "Download in Settings" else "Open Release")
          }
        }
      },
      dismissButton = {
        TextButton(onClick = { showUpdateDialog = false }) { Text("Later") }
      },
    )
  }
}
