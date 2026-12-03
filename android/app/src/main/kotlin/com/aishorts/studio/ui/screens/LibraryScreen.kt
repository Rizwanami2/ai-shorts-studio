package com.aishorts.studio.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.aishorts.studio.data.AppPreferences
import com.aishorts.studio.data.ChannelRecipes
import com.aishorts.studio.data.LocalShortsStore
import com.aishorts.studio.network.AiTextClient
import com.aishorts.studio.network.GeminiRestClient
import com.aishorts.studio.network.MetaSocialClient
import com.aishorts.studio.network.TranslationPack
import com.aishorts.studio.network.VideoItem
import com.aishorts.studio.network.YouTubeClient
import com.aishorts.studio.ui.components.PublishPrivacyAndScheduleSection
import com.aishorts.studio.ui.components.StatusPill
import com.aishorts.studio.ui.components.StudioCard
import com.aishorts.studio.ui.components.UploadDestinationsRow
import com.aishorts.studio.util.CoverGenerator
import com.aishorts.studio.util.MediaHelper
import com.aishorts.studio.util.VideoUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.util.UUID

private data class CustomUploadDraft(
  val id: String,
  val videoPath: String,
  val fileName: String,
  val durationSec: Double,
  val aspectRatio: String,
  val defaultFramePath: String?,
  val customThumbPath: String? = null,
  val title: String,
  val description: String = "",
  val tagsText: String = "Shorts",
) {
  fun toVideoItem(): VideoItem {
    val vFile = File(videoPath)
    val cleanTitle = title.trim().ifBlank { MediaHelper.cleanFilenameAsTitle(fileName) }
    val cleanTags =
      tagsText
        .split(",")
        .map { it.trim().removePrefix("#") }
        .filter { it.isNotEmpty() }
        .ifEmpty { if (aspectRatio != "16:9") listOf("Shorts") else emptyList() }
    return VideoItem(
      id = id,
      title = cleanTitle,
      description = description.trim(),
      hashtags = cleanTags,
      topic = cleanTitle,
      mode = "manual_import",
      duration_seconds = durationSec.coerceAtLeast(1.0),
      resolution = if (aspectRatio == "16:9") "1080p" else "720p",
      aspect_ratio = aspectRatio,
      template_used = "device_upload",
      voice_used = "original",
      language = "en",
      created_at = Instant.now().toString(),
      file_path = vFile.absolutePath,
      thumbnail_path = defaultFramePath,
      cover_path = customThumbPath,
      recommended_ist_slot = ChannelRecipes.recommendedIstSlot(aspectRatio),
      file_size_bytes = vFile.length(),
    )
  }
}

@Composable
fun LibraryScreen(
  preferences: AppPreferences,
  store: LocalShortsStore,
  gemini: GeminiRestClient,
  aiText: AiTextClient,
  youTubeClient: YouTubeClient,
  metaSocialClient: MetaSocialClient? = null,
  initialSelectedId: String? = null,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val metaSocial = remember(metaSocialClient) { metaSocialClient ?: MetaSocialClient(preferences) }

  var videos by remember { mutableStateOf<List<VideoItem>>(emptyList()) }
  var selectedVideo by remember { mutableStateOf<VideoItem?>(null) }
  var statusText by remember { mutableStateOf("") }
  var isError by remember { mutableStateOf(false) }
  var isBusy by remember { mutableStateOf(false) }

  var showExtendDialog by remember { mutableStateOf(false) }
  var extendPrompt by remember { mutableStateOf("Continue the scene smoothly with cinematic pacing") }
  var extendDuration by remember { mutableIntStateOf(5) }

  var showUploadDialog by remember { mutableStateOf(false) }
  var uploadTitle by remember { mutableStateOf("") }
  var uploadDescription by remember { mutableStateOf("") }
  var uploadTagsText by remember { mutableStateOf("") }
  var uploadPrivacy by remember { mutableStateOf("private") }
  var uploadCustomScheduleIso by remember { mutableStateOf<String?>(null) }
  var reviewedFacts by remember { mutableStateOf(false) }
  var reviewedRights by remember { mutableStateOf(false) }
  var reviewedSyntheticDisclosure by remember { mutableStateOf(false) }

  var showPackageDialog by remember { mutableStateOf(false) }
  var showTranslateDialog by remember { mutableStateOf(false) }
  var selectedLangPair by remember { mutableStateOf(ChannelRecipes.TRANSLATION_LANGUAGES.first()) }
  var translationPack by remember { mutableStateOf<TranslationPack?>(null) }
  var isTranslating by remember { mutableStateOf(false) }

  // Multi-select saved Library videos for batch upload + schedule
  var multiSelectMode by remember { mutableStateOf(false) }
  var selectedLibraryIds by remember { mutableStateOf<Set<String>>(emptySet()) }
  var showBatchLibraryUploadDialog by remember { mutableStateOf(false) }
  var batchLibraryPrivacy by remember { mutableStateOf("private") }
  var batchLibraryCustomScheduleIso by remember { mutableStateOf<String?>(null) }
  var batchLibraryStaggerHours by remember { mutableIntStateOf(24) }

  // Cross-platform destination toggles (shared across upload dialogs)
  var targetUploadYt by remember { mutableStateOf(youTubeClient.getStatus().isAuthorized) }
  var targetUploadFb by remember { mutableStateOf(metaSocial.hasFacebookConfig() && preferences.isAutoUploadFacebook()) }
  var targetUploadIg by remember { mutableStateOf(metaSocial.hasInstagramConfig() && preferences.isAutoUploadInstagram()) }

  // Own device single/multi video + thumbnail direct YouTube upload state
  var showCustomUploadDialog by remember { mutableStateOf(false) }
  var customBatchDrafts by remember { mutableStateOf<List<CustomUploadDraft>>(emptyList()) }
  var customSelectedDraftIndex by remember { mutableIntStateOf(0) }
  var customPrivacy by remember { mutableStateOf("private") }
  var customScheduleIso by remember { mutableStateOf<String?>(null) }
  var customStaggerHours by remember { mutableIntStateOf(24) }
  var customDialogBusy by remember { mutableStateOf(false) }
  var customDialogStatus by remember { mutableStateOf("") }

  var pendingStorageAction by remember { mutableStateOf<(() -> Unit)?>(null) }

  val refreshLibrary: () -> Unit = {
    val list = store.listVideos()
    videos = list
    selectedVideo =
      list.firstOrNull { it.id == (selectedVideo?.id ?: initialSelectedId) } ?: list.firstOrNull()
  }

  fun launchBatchUpload(
    items: List<VideoItem>,
    privacyMode: String,
    scheduleIso: String?,
    staggerHours: Int,
    uploadYt: Boolean = true,
    uploadFb: Boolean = false,
    uploadIg: Boolean = false,
  ) {
    if (items.isEmpty()) return
    scope.launch {
      isBusy = true
      isError = false
      var uploadedCount = 0
      var firstUrl: String? = null
      var firstSchedIso: String? = null
      var lastErrorMsg: String? = null

      items.forEachIndexed { idx, item ->
        val thumbUploadFile = (item.cover_path ?: item.thumbnail_path)?.let(::File)
        val schedResult =
          runCatching {
            YouTubeClient.resolvePublishAtIso(
              privacyMode = privacyMode,
              aspectRatio = item.aspect_ratio,
              customScheduleIso = scheduleIso,
              index = idx,
              staggerHours = staggerHours,
            )
          }
        if (schedResult.isFailure) {
          lastErrorMsg = schedResult.exceptionOrNull()?.message
          return@forEachIndexed
        }
        val itemSchedIso = schedResult.getOrNull()
        if (firstSchedIso == null) firstSchedIso = itemSchedIso
        val effectivePrivacy = if (itemSchedIso != null) "private" else privacyMode

        var latestItem = item
        var itemAnySuccess = false

        if (uploadYt && youTubeClient.getStatus().isAuthorized) {
          statusText = "YouTube ${idx + 1}/${items.size}: '${item.title}'..."
          youTubeClient.uploadShort(
            videoFile = File(item.file_path),
            title = item.title,
            description = item.description,
            tags = item.hashtags,
            privacyStatus = effectivePrivacy,
            isShort = item.aspect_ratio != "16:9" && item.duration_seconds <= 180.0,
            thumbnailFile = thumbUploadFile,
            publishAtIso = itemSchedIso,
          ).onSuccess { res ->
            itemAnySuccess = true
            if (firstUrl == null) firstUrl = res.shortsUrl
            latestItem =
              store.upsertVideo(
                latestItem.copy(
                  youtube_video_id = res.videoId,
                  youtube_url = res.shortsUrl,
                )
              )
            selectedVideo = latestItem
          }.onFailure { err ->
            lastErrorMsg = "YT: ${err.message}"
          }
        }

        if (uploadFb && metaSocial.hasFacebookConfig()) {
          statusText = "Facebook ${idx + 1}/${items.size}: '${item.title}'..."
          metaSocial.uploadToFacebookPage(
            videoFile = File(item.file_path),
            title = item.title,
            description = item.facebook_caption.ifBlank { item.description },
            hashtags = item.hashtags,
            thumbnailFile = thumbUploadFile,
            publishAtIso = itemSchedIso,
            isPrivateDraft = privacyMode == "private",
          ).onSuccess { fbRes ->
            itemAnySuccess = true
            if (firstUrl == null) firstUrl = fbRes.postUrl
            latestItem =
              store.upsertVideo(
                latestItem.copy(
                  facebook_post_id = fbRes.mediaId,
                  facebook_url = fbRes.postUrl,
                )
              )
            selectedVideo = latestItem
          }.onFailure { err ->
            lastErrorMsg = "FB: ${err.message}"
          }
        }

        if (uploadIg && metaSocial.hasInstagramConfig()) {
          statusText = "Instagram ${idx + 1}/${items.size}: '${item.title}'..."
          metaSocial.uploadToInstagramReel(
            videoFile = File(item.file_path),
            title = item.title,
            description = item.facebook_caption.ifBlank { item.description },
            hashtags = item.hashtags,
          ).onSuccess { igRes ->
            itemAnySuccess = true
            if (firstUrl == null) firstUrl = igRes.postUrl
            latestItem =
              store.upsertVideo(
                latestItem.copy(
                  instagram_media_id = igRes.mediaId,
                  instagram_url = igRes.postUrl,
                )
              )
            selectedVideo = latestItem
          }.onFailure { err ->
            lastErrorMsg = "IG: ${err.message}"
          }
        }

        if (itemAnySuccess) uploadedCount++
      }

      refreshLibrary()
      if (uploadedCount == items.size && lastErrorMsg == null) {
        isError = false
        statusText =
          when {
            items.size == 1 && firstSchedIso != null ->
              "Scheduled for ${YouTubeClient.formatLocalScheduleLabel(firstSchedIso)}! ${firstUrl.orEmpty()}"
            items.size == 1 ->
              "Uploaded '${items.first().title}'! ${firstUrl.orEmpty()}"
            firstSchedIso != null ->
              "Uploaded & scheduled $uploadedCount/${items.size} videos starting ${YouTubeClient.formatLocalScheduleLabel(firstSchedIso)}!"
            else ->
              "Batch uploaded $uploadedCount/${items.size} videos!"
          }
      } else {
        isError = uploadedCount == 0
        statusText =
          "Uploaded $uploadedCount/${items.size} videos. ${lastErrorMsg?.let { "Note: $it" } ?: ""}".trim()
      }
      isBusy = false
    }
  }

  val pickOwnVideosLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
      if (uris.isEmpty()) return@rememberLauncherForActivityResult
      scope.launch {
        customDialogBusy = true
        customDialogStatus = "Importing ${uris.size} video(s) from device..."
        runCatching {
          val imported = mutableListOf<CustomUploadDraft>()
          uris.forEachIndexed { idx, uri ->
            customDialogStatus = "Importing video ${idx + 1}/${uris.size}..."
            val draftId = "upload_${UUID.randomUUID().toString().take(8)}"
            val destVideo = store.videoFile(draftId)
            MediaHelper.copyVideoUriToFile(context, uri, destVideo).getOrThrow()
            val inspection = withContext(Dispatchers.IO) { VideoUtil.inspectVideoMetadata(destVideo) }
            val frameFile = store.thumbFile(draftId)
            withContext(Dispatchers.IO) { VideoUtil.extractThumbnail(destVideo, frameFile) }
            val displayName = MediaHelper.resolveDisplayName(context, uri)
            val cleanTitle = MediaHelper.cleanFilenameAsTitle(displayName)
            imported.add(
              CustomUploadDraft(
                id = draftId,
                videoPath = destVideo.absolutePath,
                fileName = displayName ?: destVideo.name,
                durationSec = inspection.durationSeconds,
                aspectRatio = inspection.aspectRatio,
                defaultFramePath = if (frameFile.exists()) frameFile.absolutePath else null,
                title = cleanTitle,
                tagsText = if (inspection.aspectRatio == "16:9") "video" else "Shorts",
              )
            )
          }
          customBatchDrafts = customBatchDrafts + imported
          if (customBatchDrafts.isNotEmpty() && customSelectedDraftIndex !in customBatchDrafts.indices) {
            customSelectedDraftIndex = 0
          } else if (imported.isNotEmpty()) {
            customSelectedDraftIndex = (customBatchDrafts.size - imported.size).coerceAtLeast(0)
          }
          customDialogStatus =
            "${customBatchDrafts.size} video(s) ready! Edit titles/thumbnails or tap Upload."
        }.onFailure { err ->
          customDialogStatus = "Video import failed: ${err.message}"
        }
        customDialogBusy = false
      }
    }

  val pickOwnThumbLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
      if (uri == null) return@rememberLauncherForActivityResult
      val activeIdx = customSelectedDraftIndex
      val activeDraft = customBatchDrafts.getOrNull(activeIdx) ?: return@rememberLauncherForActivityResult
      scope.launch {
        customDialogBusy = true
        customDialogStatus = "Importing custom thumbnail for video ${activeIdx + 1}..."
        runCatching {
          val destThumb =
            File(store.coverFile(activeDraft.id).parentFile ?: context.filesDir, "${activeDraft.id}_cover.jpg")
          MediaHelper.saveImageUriToFile(context, uri, destThumb).getOrThrow()
          customBatchDrafts =
            customBatchDrafts.mapIndexed { i, d ->
              if (i == activeIdx) d.copy(customThumbPath = destThumb.absolutePath) else d
            }
          customDialogStatus = "Custom thumbnail attached to Video ${activeIdx + 1}!"
        }.onFailure { err ->
          customDialogStatus = "Thumbnail import failed: ${err.message}"
        }
        customDialogBusy = false
      }
    }

  LaunchedEffect(initialSelectedId) { refreshLibrary() }

  val current = selectedVideo

  val saveSelectedToMovies: () -> Unit = {
    if (current != null) {
      scope.launch {
        isBusy = true
        isError = false
        statusText = "Saving MP4 to Movies/AIShortsStudio..."
        try {
          val savedPath = MediaHelper.saveVideoToMovies(context, File(current.file_path)).getOrThrow()
          statusText = "Saved video to $savedPath"
        } catch (e: Exception) {
          isError = true
          statusText = "Save failed: ${e.message}"
        } finally {
          isBusy = false
        }
      }
    }
  }

  val saveCoverToPictures: () -> Unit = {
    val coverPath = current?.cover_path ?: current?.thumbnail_path
    if (coverPath != null) {
      scope.launch {
        isBusy = true
        isError = false
        statusText = "Saving Cover PNG to Pictures/AIShortsStudio..."
        try {
          val savedPath = MediaHelper.saveImageToPictures(context, File(coverPath)).getOrThrow()
          statusText = "Saved cover to $savedPath"
        } catch (e: Exception) {
          isError = true
          statusText = "Cover save failed: ${e.message}"
        } finally {
          isBusy = false
        }
      }
    }
  }

  val storagePermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (granted) {
        pendingStorageAction?.invoke()
      } else {
        isError = true
        statusText = "Storage permission denied."
      }
      pendingStorageAction = null
    }

  val runWithStorageCheck: (() -> Unit) -> Unit = { action ->
    if (
      Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
      ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.WRITE_EXTERNAL_STORAGE,
      ) != PackageManager.PERMISSION_GRANTED
    ) {
      pendingStorageAction = action
      storagePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    } else {
      action()
    }
  }

  Column(
    modifier =
      Modifier.fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text("Library (${videos.size})", style = MaterialTheme.typography.titleLarge)
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        OutlinedButton(
          onClick = {
            customBatchDrafts = emptyList()
            customSelectedDraftIndex = 0
            customPrivacy = "private"
            customScheduleIso = null
            customStaggerHours = 24
            customDialogStatus = ""
            showCustomUploadDialog = true
          },
          enabled = !isBusy,
          shape = RoundedCornerShape(10.dp),
        ) {
          Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Upload Video(s)")
        }
        IconButton(onClick = { refreshLibrary() }, enabled = !isBusy) {
          Icon(Icons.Default.Refresh, contentDescription = "Refresh")
        }
      }
    }

    if (isBusy) {
      LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }

    if (statusText.isNotEmpty()) {
      Text(
        text = statusText,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
        style = MaterialTheme.typography.bodySmall,
      )
    }

    if (current != null) {
      StudioCard(highlighted = true) {
        Text(current.title, style = MaterialTheme.typography.titleMedium)
        Row(
          modifier = Modifier.horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          StatusPill(text = current.aspect_ratio)
          StatusPill(text = "${current.duration_seconds}s")
          StatusPill(text = current.template_used)
          if (current.youtube_url != null) {
            StatusPill(text = "Published", positive = true)
          }
        }

        val isWide = current.aspect_ratio == "16:9"
        Box(
          modifier =
            Modifier.fillMaxWidth()
              .height(if (isWide) 210.dp else 320.dp)
              .clip(RoundedCornerShape(16.dp))
              .background(Color.Black),
          contentAlignment = Alignment.Center,
        ) {
          key(current.id, current.file_path) {
            AndroidView(
              modifier = Modifier.aspectRatio(if (isWide) 16f / 9f else 9f / 16f),
              factory = { ctx ->
                VideoView(ctx).apply {
                  val controller = MediaController(ctx)
                  controller.setAnchorView(this)
                  setMediaController(controller)
                  setVideoURI(Uri.fromFile(File(current.file_path)))
                  setOnPreparedListener { mp ->
                    mp.isLooping = true
                    start()
                  }
                  setOnErrorListener { _, what, extra ->
                    isError = true
                    statusText = "Video playback error ($what/$extra)"
                    true
                  }
                }
              },
            )
          }
        }

        current.youtube_url?.let { ytUrl ->
          TextButton(onClick = { MediaHelper.openUrlInBrowser(context, ytUrl) }) {
            Text("Watch on YouTube ->")
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = { runWithStorageCheck(saveSelectedToMovies) },
            enabled = !isBusy,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Save")
          }

          if (current.duration_seconds <= 25.0) {
            OutlinedButton(
              onClick = { showExtendDialog = true },
              enabled = !isBusy,
              shape = RoundedCornerShape(12.dp),
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Extend")
            }
          }

          Button(
            onClick = {
              uploadTitle = current.title
              uploadDescription = current.description
              uploadTagsText = current.hashtags.joinToString(", ")
              reviewedFacts = false
              reviewedRights = false
              reviewedSyntheticDisclosure = false
              showUploadDialog = true
            },
            enabled = !isBusy,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.weight(1.2f),
          ) {
            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Publish")
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (current.cover_path != null || current.thumbnail_path != null) {
            OutlinedButton(
              onClick = { runWithStorageCheck(saveCoverToPictures) },
              enabled = !isBusy,
              shape = RoundedCornerShape(50),
            ) {
              Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
              Spacer(Modifier.width(4.dp))
              Text("Cover PNG")
            }
          }
          OutlinedButton(
            onClick = { showPackageDialog = true },
            enabled = !isBusy,
            shape = RoundedCornerShape(50),
          ) {
            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Feed & Pack")
          }
          OutlinedButton(
            onClick = {
              translationPack = null
              showTranslateDialog = true
            },
            enabled = !isBusy,
            shape = RoundedCornerShape(50),
          ) {
            Icon(Icons.Default.Translate, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
            Text("Translate")
          }
          OutlinedButton(
            onClick = {
              runCatching {
                MediaHelper.shareToFacebookApp(
                  context = context,
                  videoFile = File(current.file_path),
                  title = current.title,
                  caption = current.facebook_caption.ifBlank { current.description },
                )
              }.onFailure { e ->
                isError = true
                statusText = "FB share failed: ${e.message}"
              }
            },
            enabled = !isBusy,
            shape = RoundedCornerShape(50),
          ) {
            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text("Share FB")
          }
          OutlinedButton(
            onClick = {
              runCatching {
                MediaHelper.shareToInstagramReels(
                  context = context,
                  videoFile = File(current.file_path),
                  caption = MetaSocialClient.buildSocialCaption(current.title, current.description, current.hashtags),
                )
              }.onFailure { e ->
                isError = true
                statusText = "IG share failed: ${e.message}"
              }
            },
            enabled = !isBusy,
            shape = RoundedCornerShape(50),
          ) {
            Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text("Share IG")
          }
        }
      }
    } else {
      StudioCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            Icons.Default.VideoLibrary,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(28.dp),
          )
          Spacer(Modifier.width(12.dp))
          Column {
            Text("No videos yet", style = MaterialTheme.typography.titleMedium)
            Text(
              "Create in Studio or tap 'Upload Video' above to pick any video + thumbnail from your phone and upload directly to YouTube.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }

    // Visual Thumbnail Gallery List + Multi-Select Batch Upload
    if (videos.isNotEmpty()) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text("Saved Videos (${videos.size})", style = MaterialTheme.typography.titleMedium)
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          if (multiSelectMode && selectedLibraryIds.isNotEmpty()) {
            Button(
              onClick = {
                batchLibraryPrivacy = "private"
                batchLibraryCustomScheduleIso = null
                batchLibraryStaggerHours = 24
                showBatchLibraryUploadDialog = true
              },
              enabled = !isBusy,
              shape = RoundedCornerShape(10.dp),
            ) {
              Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(15.dp))
              Spacer(Modifier.width(4.dp))
              Text("Upload (${selectedLibraryIds.size})")
            }
          }
          FilterChip(
            selected = multiSelectMode,
            onClick = {
              multiSelectMode = !multiSelectMode
              if (!multiSelectMode) selectedLibraryIds = emptySet()
            },
            label = { Text(if (multiSelectMode) "Done" else "Multi-Select") },
          )
        }
      }
    }

    videos.forEach { item ->
      val isSelected =
        if (multiSelectMode) selectedLibraryIds.contains(item.id)
        else item.id == current?.id
      val thumbPath = item.cover_path ?: item.thumbnail_path
      val thumbBmp = remember(thumbPath) {
        thumbPath?.let { p -> BitmapFactory.decodeFile(p)?.asImageBitmap() }
      }
      StudioCard(
        highlighted = isSelected,
        modifier =
          Modifier.clickable {
            if (multiSelectMode) {
              selectedLibraryIds =
                if (selectedLibraryIds.contains(item.id)) selectedLibraryIds - item.id
                else selectedLibraryIds + item.id
            } else {
              selectedVideo = item
            }
          },
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          if (multiSelectMode) {
            Checkbox(
              checked = selectedLibraryIds.contains(item.id),
              onCheckedChange = { checked ->
                selectedLibraryIds =
                  if (checked) selectedLibraryIds + item.id
                  else selectedLibraryIds - item.id
              },
            )
          }
          Box(
            modifier =
              Modifier.width(56.dp)
                .height(78.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
          ) {
            if (thumbBmp != null) {
              Image(
                bitmap = thumbBmp,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
              )
            } else {
              Text(item.aspect_ratio, style = MaterialTheme.typography.labelSmall)
            }
          }

          Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Text(
              item.title,
              style = MaterialTheme.typography.titleSmall,
              maxLines = 2,
              overflow = TextOverflow.Ellipsis,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              StatusPill(text = "${item.duration_seconds}s • ${item.aspect_ratio}")
              if (item.youtube_url != null) {
                StatusPill(text = "YT", positive = true)
              }
              if (item.facebook_url != null) {
                StatusPill(text = "FB", positive = true)
              }
              if (item.instagram_url != null) {
                StatusPill(text = "IG", positive = true)
              }
            }
          }

          IconButton(
            onClick = {
              item.cover_path?.let { File(it).delete() }
              store.deleteVideo(item.id)
              statusText = "Deleted ${item.title}"
              refreshLibrary()
            }
          ) {
            Icon(
              Icons.Default.Delete,
              contentDescription = "Delete",
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }

  if (showExtendDialog && current != null) {
    AlertDialog(
      onDismissRequest = { showExtendDialog = false },
      title = { Text("Extend Clip (max 30s)") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedTextField(
            value = extendPrompt,
            onValueChange = { extendPrompt = it },
            label = { Text("Continuation prompt") },
            minLines = 2,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(3, 5, 10).forEach { sec ->
              FilterChip(
                selected = extendDuration == sec,
                onClick = { extendDuration = sec },
                label = { Text("+${sec}s") },
              )
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            showExtendDialog = false
            val apiKey = preferences.getGeminiApiKey()
            if (apiKey.isBlank()) {
              isError = true
              statusText = "Add your Gemini API Key in Settings first to extend clips."
              return@Button
            }
            scope.launch {
              isBusy = true
              isError = false
              statusText = "Extending clip in Gemini Omni cloud..."
              val newId = UUID.randomUUID().toString().replace("-", "").take(12)
              val outFile = store.videoFile(newId)
              val partFile = File(context.cacheDir, "ext_$newId.mp4")
              val thumbFile = store.thumbFile(newId)
              val coverFile = store.coverFile(newId)
              try {
                var newInteractionId: String? = null
                withContext(Dispatchers.IO) {
                  val (bytes, id) =
                    gemini.extendOmniVideo(
                      apiKey = apiKey,
                      sourceFile = File(current.file_path),
                      previousInteractionId = current.interaction_id,
                      prompt = extendPrompt.trim(),
                      durationSec = extendDuration,
                      resolution = current.resolution,
                      aspectRatio = current.aspect_ratio,
                    )
                  newInteractionId = id
                  partFile.writeBytes(bytes)
                  VideoUtil.concatMp4Files(
                    firstFile = File(current.file_path),
                    secondFile = partFile,
                    outFile = outFile,
                  )
                }

                val hasThumb = withContext(Dispatchers.IO) { VideoUtil.extractThumbnail(outFile, thumbFile) }
                val themeObj =
                  ChannelRecipes.VISUAL_THEMES.firstOrNull { it.id == current.template_used }
                    ?: ChannelRecipes.VISUAL_THEMES.first()
                val hasCover =
                  withContext(Dispatchers.IO) {
                    CoverGenerator.generateCoverPng(
                      context = context,
                      sourceThumbFile = thumbFile.takeIf { hasThumb },
                      outCoverFile = coverFile,
                      title = current.title,
                      brandLabel = preferences.getBrandLabel(),
                      theme = themeObj,
                      aspectRatio = current.aspect_ratio,
                    )
                  }
                val dur = withContext(Dispatchers.IO) { VideoUtil.measureDurationSeconds(outFile) }
                val created =
                  store.upsertVideo(
                    current.copy(
                      id = newId,
                      title = "${current.title.take(85)} (Ext)",
                      duration_seconds = dur,
                      created_at = Instant.now().toString(),
                      file_path = outFile.absolutePath,
                      thumbnail_path = if (hasThumb) thumbFile.absolutePath else null,
                      cover_path = if (hasCover) coverFile.absolutePath else null,
                      interaction_id = newInteractionId,
                      youtube_video_id = null,
                      youtube_url = null,
                      file_size_bytes = outFile.length(),
                    )
                  )
                selectedVideo = created
                refreshLibrary()
                statusText = "Extended video ready (${dur}s)!"
              } catch (e: Exception) {
                outFile.delete()
                thumbFile.delete()
                coverFile.delete()
                isError = true
                statusText = "Extend failed: ${e.message}"
              } finally {
                partFile.delete()
                isBusy = false
              }
            }
          }
        ) {
          Text("Extend")
        }
      },
      dismissButton = { TextButton(onClick = { showExtendDialog = false }) { Text("Cancel") } },
    )
  }

  if (showUploadDialog && current != null) {
    val tagsList =
      uploadTagsText.split(",").map { it.trim().removePrefix("#") }.filter { it.isNotEmpty() }
    val preflightScore =
      ChannelRecipes.auditSeoPreflight(
        title = uploadTitle,
        description = uploadDescription,
        hashtags = tagsList,
        hook = uploadTitle,
        aspectRatio = current.aspect_ratio,
      ).score
    val istSlot =
      current.recommended_ist_slot.ifBlank { ChannelRecipes.recommendedIstSlot(current.aspect_ratio) }

    AlertDialog(
      onDismissRequest = { showUploadDialog = false },
      title = { Text("Publish Review Gate") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          StatusPill(text = "SEO $preflightScore/100 • $istSlot", positive = preflightScore >= 80)
          OutlinedTextField(
            value = uploadTitle,
            onValueChange = { uploadTitle = it },
            label = { Text("Title") },
            singleLine = true,
          )
          OutlinedTextField(
            value = uploadDescription,
            onValueChange = { uploadDescription = it },
            label = { Text("Description") },
            minLines = 2,
          )
          OutlinedTextField(
            value = uploadTagsText,
            onValueChange = { uploadTagsText = it },
            label = { Text("Tags (comma separated)") },
            singleLine = true,
          )
          UploadDestinationsRow(
            ytAuthorized = youTubeClient.getStatus().isAuthorized,
            uploadYt = targetUploadYt,
            onUploadYtChange = { targetUploadYt = it },
            fbConfigured = metaSocial.hasFacebookConfig(),
            uploadFb = targetUploadFb,
            onUploadFbChange = { targetUploadFb = it },
            igConfigured = metaSocial.hasInstagramConfig(),
            uploadIg = targetUploadIg,
            onUploadIgChange = { targetUploadIg = it },
          )
          PublishPrivacyAndScheduleSection(
            privacyMode = uploadPrivacy,
            onPrivacyModeChange = { uploadPrivacy = it },
            customScheduleIso = uploadCustomScheduleIso,
            onCustomScheduleIsoChange = { uploadCustomScheduleIso = it },
          )
          Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = reviewedFacts, onCheckedChange = { reviewedFacts = it })
            Text("Title, facts & credits reviewed", style = MaterialTheme.typography.bodySmall)
          }
          Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = reviewedRights, onCheckedChange = { reviewedRights = it })
            Text("Audio, visuals & policy OK", style = MaterialTheme.typography.bodySmall)
          }
          Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
              checked = reviewedSyntheticDisclosure,
              onCheckedChange = { reviewedSyntheticDisclosure = it },
            )
            Text("Altered/synthetic flag noted", style = MaterialTheme.typography.bodySmall)
          }
          OutlinedButton(
            onClick = {
              showUploadDialog = false
              try {
                MediaHelper.shareToYouTubeApp(
                  context = context,
                  videoFile = File(current.file_path),
                  title = uploadTitle,
                  description = uploadDescription,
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
            showUploadDialog = false
            val updatedMeta =
              current.copy(
                title = uploadTitle.take(100),
                description = uploadDescription,
                hashtags = tagsList,
              )
            store.upsertVideo(updatedMeta)
            launchBatchUpload(
              items = listOf(updatedMeta),
              privacyMode = uploadPrivacy,
              scheduleIso = uploadCustomScheduleIso,
              staggerHours = 0,
              uploadYt = targetUploadYt,
              uploadFb = targetUploadFb,
              uploadIg = targetUploadIg,
            )
          },
          enabled = reviewedFacts && reviewedRights && reviewedSyntheticDisclosure,
        ) {
          Text("Approve & Upload")
        }
      },
      dismissButton = { TextButton(onClick = { showUploadDialog = false }) { Text("Cancel") } },
    )
  }

  if (showPackageDialog && current != null) {
    val previewPath = current.cover_path ?: current.thumbnail_path
    val coverBitmap = remember(previewPath) {
      previewPath?.let { path -> BitmapFactory.decodeFile(path)?.asImageBitmap() }
    }
    val channelName = preferences.getYouTubeChannelTitle().ifBlank { preferences.getBrandLabel() }
    val packText =
      remember(current.id, current.youtube_url, current.facebook_caption, current.pinned_comment) {
        ChannelRecipes.formatMultiPlatformPack(current)
      }
    val pinnedText =
      current.pinned_comment.ifBlank {
        "What's your theory about ${current.topic}? A) Real history B) Unexplained mystery"
      }

    AlertDialog(
      onDismissRequest = { showPackageDialog = false },
      title = { Text("Cover, Feed & Pack") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          if (coverBitmap != null) {
            Image(
              bitmap = coverBitmap,
              contentDescription = "Cover PNG",
              contentScale = ContentScale.Fit,
              modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(12.dp)),
            )
          }

          Row(
            modifier =
              Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF0F0F0F))
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Box(
              modifier =
                if (current.aspect_ratio == "16:9") {
                  Modifier.width(96.dp).height(54.dp).clip(RoundedCornerShape(8.dp)).background(Color.DarkGray)
                } else {
                  Modifier.width(54.dp).height(90.dp).clip(RoundedCornerShape(8.dp)).background(Color.DarkGray)
                },
              contentAlignment = Alignment.Center,
            ) {
              if (coverBitmap != null) {
                Image(
                  bitmap = coverBitmap,
                  contentDescription = null,
                  contentScale = ContentScale.Crop,
                  modifier = Modifier.fillMaxSize(),
                )
              }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(current.title, color = Color.White, style = MaterialTheme.typography.titleSmall, maxLines = 2)
              Text("$channelName • ${current.duration_seconds}s", color = Color(0xFFAAAAAA), style = MaterialTheme.typography.bodySmall)
            }
          }

          OutlinedButton(
            onClick = {
              MediaHelper.copyText(context, "Pinned Comment", pinnedText)
              statusText = "Copied Pinned Comment!"
            },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Copy Pinned Comment")
          }

          OutlinedTextField(
            value = packText,
            onValueChange = {},
            readOnly = true,
            label = { Text("Multi-Platform Pack") },
            minLines = 5,
            maxLines = 8,
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            MediaHelper.copyText(context, "Upload Package", packText)
            statusText = "Copied Upload Package!"
            showPackageDialog = false
          }
        ) {
          Text("Copy All")
        }
      },
      dismissButton = {
        TextButton(
          onClick = {
            MediaHelper.shareText(context, current.title, packText)
            showPackageDialog = false
          }
        ) {
          Text("Share")
        }
      },
    )
  }

  if (showTranslateDialog && current != null) {
    AlertDialog(
      onDismissRequest = { showTranslateDialog = false },
      title = { Text("Translate & .SRT") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            ChannelRecipes.TRANSLATION_LANGUAGES.forEach { pair ->
              FilterChip(
                selected = selectedLangPair.first == pair.first,
                enabled = !isTranslating,
                onClick = { selectedLangPair = pair },
                label = { Text(pair.second) },
              )
            }
          }
          Button(
            onClick = {
              scope.launch {
                isTranslating = true
                isError = false
                runCatching {
                  aiText.translateShortPack(current, selectedLangPair.first, selectedLangPair.second)
                }.onSuccess { res ->
                  translationPack = res
                }.onFailure { err ->
                  isError = true
                  statusText = "Translation failed: ${err.message}"
                }
                isTranslating = false
              }
            },
            enabled = !isTranslating,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Text(if (isTranslating) "Translating..." else "Translate (${selectedLangPair.second})")
          }
          translationPack?.let { pack ->
            Text(pack.title, style = MaterialTheme.typography.titleSmall)
            Text(pack.description, style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
              value = pack.srtCaptions,
              onValueChange = {},
              readOnly = true,
              label = { Text(".SRT Captions") },
              minLines = 4,
              maxLines = 7,
            )
            OutlinedButton(
              onClick = {
                MediaHelper.copyText(context, "${pack.languageName} SRT", pack.srtCaptions)
                statusText = "Copied ${pack.languageName} .SRT captions!"
              },
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text("Copy .SRT")
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showTranslateDialog = false }) { Text("Done") }
      },
    )
  }

  if (showBatchLibraryUploadDialog) {
    val batchItems = videos.filter { selectedLibraryIds.contains(it.id) }
    val ytAuthorized = youTubeClient.getStatus().isAuthorized
    val anyPlatformReady =
      (targetUploadYt && ytAuthorized) ||
        (targetUploadFb && metaSocial.hasFacebookConfig()) ||
        (targetUploadIg && metaSocial.hasInstagramConfig())
    AlertDialog(
      onDismissRequest = { showBatchLibraryUploadDialog = false },
      title = { Text("Batch Upload (${batchItems.size} Videos)") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Text(
            "Selected videos: ${batchItems.joinToString(", ") { it.title.take(22) }}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          UploadDestinationsRow(
            ytAuthorized = ytAuthorized,
            uploadYt = targetUploadYt,
            onUploadYtChange = { targetUploadYt = it },
            fbConfigured = metaSocial.hasFacebookConfig(),
            uploadFb = targetUploadFb,
            onUploadFbChange = { targetUploadFb = it },
            igConfigured = metaSocial.hasInstagramConfig(),
            uploadIg = targetUploadIg,
            onUploadIgChange = { targetUploadIg = it },
          )
          PublishPrivacyAndScheduleSection(
            privacyMode = batchLibraryPrivacy,
            onPrivacyModeChange = { batchLibraryPrivacy = it },
            customScheduleIso = batchLibraryCustomScheduleIso,
            onCustomScheduleIsoChange = { batchLibraryCustomScheduleIso = it },
            showStaggerOption = batchItems.size > 1,
            staggerHours = batchLibraryStaggerHours,
            onStaggerHoursChange = { batchLibraryStaggerHours = it },
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            showBatchLibraryUploadDialog = false
            if (!anyPlatformReady) {
              isError = true
              statusText = "Connect YouTube, Facebook Page, or Instagram in Settings first."
              return@Button
            }
            multiSelectMode = false
            selectedLibraryIds = emptySet()
            launchBatchUpload(
              items = batchItems,
              privacyMode = batchLibraryPrivacy,
              scheduleIso = batchLibraryCustomScheduleIso,
              staggerHours = batchLibraryStaggerHours,
              uploadYt = targetUploadYt,
              uploadFb = targetUploadFb,
              uploadIg = targetUploadIg,
            )
          },
          enabled = batchItems.isNotEmpty() && (batchLibraryPrivacy != "custom_schedule" || !batchLibraryCustomScheduleIso.isNullOrBlank()),
        ) {
          Text(if (anyPlatformReady) "Upload All (${batchItems.size})" else "Connect Platforms")
        }
      },
      dismissButton = {
        TextButton(onClick = { showBatchLibraryUploadDialog = false }) { Text("Cancel") }
      },
    )
  }

  if (showCustomUploadDialog) {
    val activeIdx = customSelectedDraftIndex.coerceIn(0, (customBatchDrafts.size - 1).coerceAtLeast(0))
    val activeDraft = customBatchDrafts.getOrNull(activeIdx)
    val activeThumbPreview = activeDraft?.customThumbPath ?: activeDraft?.defaultFramePath
    val customThumbBitmap =
      remember(activeThumbPreview, customDialogStatus, activeIdx) {
        activeThumbPreview?.let { p -> BitmapFactory.decodeFile(p)?.asImageBitmap() }
      }
    val ytAuthorized = youTubeClient.getStatus().isAuthorized

    fun updateActiveDraft(transform: (CustomUploadDraft) -> CustomUploadDraft) {
      customBatchDrafts =
        customBatchDrafts.mapIndexed { idx, item ->
          if (idx == activeIdx) transform(item) else item
        }
    }

    AlertDialog(
      onDismissRequest = { if (!customDialogBusy) showCustomUploadDialog = false },
      title = {
        Text(
          if (customBatchDrafts.size <= 1) "Upload Own Video(s) to YouTube"
          else "Upload ${customBatchDrafts.size} Own Videos",
        )
      },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          if (customDialogBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
          }
          if (customDialogStatus.isNotBlank()) {
            Text(
              customDialogStatus,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.secondary,
            )
          }

          OutlinedButton(
            onClick = { pickOwnVideosLauncher.launch("video/*") },
            enabled = !customDialogBusy,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
              if (customBatchDrafts.isEmpty()) "1. Select 1 or More Videos from Phone"
              else "Add More Videos (${customBatchDrafts.size} selected)",
            )
          }

          if (customBatchDrafts.isNotEmpty()) {
            Row(
              modifier = Modifier.horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              customBatchDrafts.forEachIndexed { idx, draft ->
                FilterChip(
                  selected = idx == activeIdx,
                  onClick = { customSelectedDraftIndex = idx },
                  label = { Text("${idx + 1}. ${draft.title.take(14)}") },
                  trailingIcon =
                    if (customBatchDrafts.size > 1) {
                      {
                        Icon(
                          Icons.Default.Close,
                          contentDescription = "Remove",
                          modifier =
                            Modifier.size(14.dp).clickable {
                              customBatchDrafts = customBatchDrafts.filterIndexed { i, _ -> i != idx }
                              customSelectedDraftIndex =
                                customSelectedDraftIndex.coerceIn(0, (customBatchDrafts.size - 1).coerceAtLeast(0))
                            },
                        )
                      }
                    } else null,
                )
              }
            }
          }

          if (activeDraft != null) {
            StatusPill(
              text = "Video ${activeIdx + 1}: ${activeDraft.durationSec}s • ${activeDraft.aspectRatio}",
              positive = true,
            )

            if (customThumbBitmap != null) {
              Image(
                bitmap = customThumbBitmap,
                contentDescription = "Thumbnail preview",
                contentScale = ContentScale.Crop,
                modifier =
                  Modifier.fillMaxWidth()
                    .height(115.dp)
                    .clip(RoundedCornerShape(10.dp)),
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              OutlinedButton(
                onClick = { pickOwnThumbLauncher.launch("image/*") },
                enabled = !customDialogBusy,
                modifier = Modifier.weight(1f),
              ) {
                Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (activeDraft.customThumbPath == null) "Pick Thumb" else "Change Thumb")
              }
              OutlinedButton(
                onClick = {
                  scope.launch {
                    val gemKey = preferences.getGeminiApiKey()
                    if (gemKey.isBlank()) {
                      customDialogStatus = "Set your Gemini API key in Settings for AI thumbnails."
                      return@launch
                    }
                    customDialogBusy = true
                    customDialogStatus = "Generating AI thumbnail for Video ${activeIdx + 1}..."
                    runCatching {
                      val promptHint =
                        activeDraft.title.ifBlank { MediaHelper.cleanFilenameAsTitle(activeDraft.fileName) }
                      val (bytes, _) =
                        gemini.generateKeyframeImage(
                          apiKey = gemKey,
                          prompt = "Dramatic YouTube thumbnail artwork for: $promptHint",
                          aspectRatio = activeDraft.aspectRatio,
                        )
                      val outCover =
                        File(store.coverFile(activeDraft.id).parentFile ?: context.filesDir, "${activeDraft.id}_cover.jpg")
                      withContext(Dispatchers.IO) { outCover.writeBytes(bytes) }
                      updateActiveDraft { it.copy(customThumbPath = outCover.absolutePath) }
                    }.onSuccess {
                      customDialogStatus = "AI thumbnail generated for Video ${activeIdx + 1}!"
                    }.onFailure { err ->
                      customDialogStatus = "AI thumbnail failed: ${err.message}"
                    }
                    customDialogBusy = false
                  }
                },
                enabled = !customDialogBusy,
                modifier = Modifier.weight(1f),
              ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("AI Thumb")
              }
            }

            OutlinedTextField(
              value = activeDraft.title,
              onValueChange = { v -> updateActiveDraft { it.copy(title = v) } },
              label = { Text("YouTube Title (${activeIdx + 1}/${customBatchDrafts.size})") },
              placeholder = { Text("Enter catchy title or short hint") },
              singleLine = true,
            )
            OutlinedTextField(
              value = activeDraft.description,
              onValueChange = { v -> updateActiveDraft { it.copy(description = v) } },
              label = { Text("Description") },
              placeholder = { Text("Write description or use AI Auto-Fill") },
              minLines = 2,
            )
            OutlinedTextField(
              value = activeDraft.tagsText,
              onValueChange = { v -> updateActiveDraft { it.copy(tagsText = v) } },
              label = { Text("Hashtags / Tags (comma separated)") },
              singleLine = true,
            )

            OutlinedButton(
              onClick = {
                scope.launch {
                  customDialogBusy = true
                  val targets = customBatchDrafts
                  runCatching {
                    val updated =
                      targets.mapIndexed { idx, draft ->
                        customDialogStatus = "AI Auto-Filling ${idx + 1}/${targets.size}..."
                        val hint = draft.title.ifBlank { MediaHelper.cleanFilenameAsTitle(draft.fileName) }
                        val (aiTitle, aiDesc, aiTags) =
                          aiText.generateMetadataForUploadedVideo(
                            topicOrHint = hint,
                            aspectRatio = draft.aspectRatio,
                            durationSeconds = draft.durationSec.coerceAtLeast(15.0),
                          )
                        draft.copy(
                          title = aiTitle,
                          description = aiDesc,
                          tagsText = aiTags.joinToString(", "),
                        )
                      }
                    customBatchDrafts = updated
                  }.onSuccess {
                    customDialogStatus = "AI metadata filled for all ${targets.size} video(s)!"
                  }.onFailure { err ->
                    customDialogStatus = "AI Auto-Fill error: ${err.message}"
                  }
                  customDialogBusy = false
                }
              },
              enabled = !customDialogBusy,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
              Spacer(Modifier.width(6.dp))
              Text(
                if (customBatchDrafts.size <= 1) "AI Auto-Fill Title, Desc & Tags"
                else "AI Auto-Fill All (${customBatchDrafts.size} Videos)",
              )
            }

            UploadDestinationsRow(
              ytAuthorized = ytAuthorized,
              uploadYt = targetUploadYt,
              onUploadYtChange = { targetUploadYt = it },
              fbConfigured = metaSocial.hasFacebookConfig(),
              uploadFb = targetUploadFb,
              onUploadFbChange = { targetUploadFb = it },
              igConfigured = metaSocial.hasInstagramConfig(),
              uploadIg = targetUploadIg,
              onUploadIgChange = { targetUploadIg = it },
            )
            PublishPrivacyAndScheduleSection(
              privacyMode = customPrivacy,
              onPrivacyModeChange = { customPrivacy = it },
              customScheduleIso = customScheduleIso,
              onCustomScheduleIsoChange = { customScheduleIso = it },
              showStaggerOption = customBatchDrafts.size > 1,
              staggerHours = customStaggerHours,
              onStaggerHoursChange = { customStaggerHours = it },
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = {
                val savedItems = customBatchDrafts.map { store.upsertVideo(it.toVideoItem()) }
                selectedVideo = savedItems.firstOrNull()
                refreshLibrary()
                showCustomUploadDialog = false
                isError = false
                statusText = "Saved ${savedItems.size} video(s) to Library!"
              },
              enabled = !customDialogBusy && customBatchDrafts.isNotEmpty(),
              modifier = Modifier.weight(1f),
            ) {
              Text("Save Only")
            }
            TextButton(
              onClick = { showCustomUploadDialog = false },
              enabled = !customDialogBusy,
            ) {
              Text("Cancel")
            }
          }
        }
      },
      confirmButton = {
        val anyTargetReady =
          (targetUploadYt && ytAuthorized) ||
            (targetUploadFb && metaSocial.hasFacebookConfig()) ||
            (targetUploadIg && metaSocial.hasInstagramConfig())
        Button(
          onClick = {
            val savedItems = customBatchDrafts.map { store.upsertVideo(it.toVideoItem()) }
            selectedVideo = savedItems.firstOrNull()
            refreshLibrary()
            if (!anyTargetReady) {
              showCustomUploadDialog = false
              isError = true
              statusText = "Saved ${savedItems.size} video(s) to Library. Connect YouTube, Facebook, or Instagram in Settings."
              return@Button
            }
            showCustomUploadDialog = false
            launchBatchUpload(
              items = savedItems,
              privacyMode = customPrivacy,
              scheduleIso = customScheduleIso,
              staggerHours = customStaggerHours,
              uploadYt = targetUploadYt,
              uploadFb = targetUploadFb,
              uploadIg = targetUploadIg,
            )
          },
          enabled =
            !customDialogBusy &&
              customBatchDrafts.isNotEmpty() &&
              (customPrivacy != "custom_schedule" || !customScheduleIso.isNullOrBlank()),
        ) {
          Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text(
            when {
              !anyTargetReady -> "Save & Connect"
              customBatchDrafts.size > 1 -> "Upload All (${customBatchDrafts.size})"
              customPrivacy == "custom_schedule" || customPrivacy == "scheduled" -> "Schedule Upload"
              else -> "Upload Now"
            },
          )
        }
      },
    )
  }
}
