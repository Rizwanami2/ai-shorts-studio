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
import com.aishorts.studio.network.TranslationPack
import com.aishorts.studio.network.VideoItem
import com.aishorts.studio.network.YouTubeClient
import com.aishorts.studio.ui.components.StatusPill
import com.aishorts.studio.ui.components.StudioCard
import com.aishorts.studio.util.CoverGenerator
import com.aishorts.studio.util.MediaHelper
import com.aishorts.studio.util.VideoUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.util.UUID

@Composable
fun LibraryScreen(
  preferences: AppPreferences,
  store: LocalShortsStore,
  gemini: GeminiRestClient,
  aiText: AiTextClient,
  youTubeClient: YouTubeClient,
  initialSelectedId: String? = null,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()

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
  var reviewedFacts by remember { mutableStateOf(false) }
  var reviewedRights by remember { mutableStateOf(false) }
  var reviewedSyntheticDisclosure by remember { mutableStateOf(false) }

  var showPackageDialog by remember { mutableStateOf(false) }
  var showTranslateDialog by remember { mutableStateOf(false) }
  var selectedLangPair by remember { mutableStateOf(ChannelRecipes.TRANSLATION_LANGUAGES.first()) }
  var translationPack by remember { mutableStateOf<TranslationPack?>(null) }
  var isTranslating by remember { mutableStateOf(false) }

  // Own device video + thumbnail direct YouTube upload state
  var showCustomUploadDialog by remember { mutableStateOf(false) }
  var customDraftId by remember { mutableStateOf("") }
  var customVideoPath by remember { mutableStateOf<String?>(null) }
  var customThumbPath by remember { mutableStateOf<String?>(null) }
  var customDefaultFramePath by remember { mutableStateOf<String?>(null) }
  var customVideoName by remember { mutableStateOf("") }
  var customDurationSec by remember { mutableStateOf(0.0) }
  var customAspectRatio by remember { mutableStateOf("9:16") }
  var customTitle by remember { mutableStateOf("") }
  var customDescription by remember { mutableStateOf("") }
  var customTagsText by remember { mutableStateOf("Shorts") }
  var customPrivacy by remember { mutableStateOf("private") }
  var customDialogBusy by remember { mutableStateOf(false) }
  var customDialogStatus by remember { mutableStateOf("") }

  var pendingStorageAction by remember { mutableStateOf<(() -> Unit)?>(null) }

  val pickOwnVideoLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
      if (uri == null) return@rememberLauncherForActivityResult
      scope.launch {
        customDialogBusy = true
        customDialogStatus = "Importing video from device..."
        runCatching {
          val draftId = customDraftId.ifBlank { "upload_${UUID.randomUUID().toString().take(8)}" }
          customDraftId = draftId
          val destVideo = store.videoFile(draftId)
          MediaHelper.copyVideoUriToFile(context, uri, destVideo).getOrThrow()
          val inspection = withContext(Dispatchers.IO) { VideoUtil.inspectVideoMetadata(destVideo) }
          val frameFile = store.thumbFile(draftId)
          withContext(Dispatchers.IO) { VideoUtil.extractThumbnail(destVideo, frameFile) }
          val displayName = MediaHelper.resolveDisplayName(context, uri)
          customVideoPath = destVideo.absolutePath
          customVideoName = displayName ?: destVideo.name
          customDurationSec = inspection.durationSeconds
          customAspectRatio = inspection.aspectRatio
          customDefaultFramePath = if (frameFile.exists()) frameFile.absolutePath else null
          if (customTitle.isBlank()) {
            customTitle = MediaHelper.cleanFilenameAsTitle(displayName)
          }
          customDialogStatus = "Ready: ${inspection.durationSeconds}s • ${inspection.aspectRatio}"
        }.onFailure { err ->
          customDialogStatus = "Video import failed: ${err.message}"
        }
        customDialogBusy = false
      }
    }

  val pickOwnThumbLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
      if (uri == null) return@rememberLauncherForActivityResult
      scope.launch {
        customDialogBusy = true
        customDialogStatus = "Importing custom thumbnail..."
        runCatching {
          val draftId = customDraftId.ifBlank { "upload_${UUID.randomUUID().toString().take(8)}" }
          customDraftId = draftId
          val destThumb = File(store.coverFile(draftId).parentFile ?: context.filesDir, "${draftId}_cover.jpg")
          MediaHelper.saveImageUriToFile(context, uri, destThumb).getOrThrow()
          customThumbPath = destThumb.absolutePath
          customDialogStatus = "Custom thumbnail attached!"
        }.onFailure { err ->
          customDialogStatus = "Thumbnail import failed: ${err.message}"
        }
        customDialogBusy = false
      }
    }

  val refreshLibrary: () -> Unit = {
    val list = store.listVideos()
    videos = list
    selectedVideo =
      list.firstOrNull { it.id == (selectedVideo?.id ?: initialSelectedId) } ?: list.firstOrNull()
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
            customDraftId = "upload_${UUID.randomUUID().toString().take(8)}"
            customVideoPath = null
            customThumbPath = null
            customDefaultFramePath = null
            customVideoName = ""
            customDurationSec = 0.0
            customAspectRatio = "9:16"
            customTitle = ""
            customDescription = ""
            customTagsText = "Shorts"
            customPrivacy = "private"
            customDialogStatus = ""
            showCustomUploadDialog = true
          },
          enabled = !isBusy,
          shape = RoundedCornerShape(10.dp),
        ) {
          Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Upload Video")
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

    // Visual Thumbnail Gallery List
    videos.forEach { item ->
      val isSelected = item.id == current?.id
      val thumbPath = item.cover_path ?: item.thumbnail_path
      val thumbBmp = remember(thumbPath) {
        thumbPath?.let { p -> BitmapFactory.decodeFile(p)?.asImageBitmap() }
      }
      StudioCard(
        highlighted = isSelected,
        modifier = Modifier.clickable { selectedVideo = item },
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
                StatusPill(text = "Live", positive = true)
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
          Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("private", "unlisted", "public", "scheduled").forEach { modeOpt ->
              FilterChip(
                selected = uploadPrivacy == modeOpt,
                onClick = { uploadPrivacy = modeOpt },
                label = { Text(if (modeOpt == "scheduled") "Peak IST" else modeOpt) },
              )
            }
          }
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
            scope.launch {
              isBusy = true
              isError = false
              statusText = "Uploading to YouTube Data API v3..."
              val thumbUploadFile = (current.cover_path ?: current.thumbnail_path)?.let(::File)
              val scheduledIso =
                if (uploadPrivacy == "scheduled") {
                  YouTubeClient.computeNextPeakIstPublishAtIso(current.aspect_ratio)
                } else null
              val result =
                youTubeClient.uploadShort(
                  videoFile = File(current.file_path),
                  title = uploadTitle,
                  description = uploadDescription,
                  tags = tagsList,
                  privacyStatus = if (scheduledIso != null) "private" else uploadPrivacy,
                  isShort = current.aspect_ratio != "16:9" && current.duration_seconds <= 180.0,
                  thumbnailFile = thumbUploadFile,
                  publishAtIso = scheduledIso,
                )
              result.onSuccess { res ->
                val updated =
                  store.upsertVideo(
                    current.copy(
                      youtube_video_id = res.videoId,
                      youtube_url = res.shortsUrl,
                    )
                  )
                selectedVideo = updated
                refreshLibrary()
                statusText =
                  when {
                    scheduledIso != null -> "Scheduled for $istSlot! ${res.shortsUrl}"
                    res.thumbnailUploaded -> "Published with thumbnail! ${res.shortsUrl}"
                    else -> "Published! ${res.shortsUrl}"
                  }
              }.onFailure { err ->
                isError = true
                statusText = "Upload error: ${err.message}"
              }
              isBusy = false
            }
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

  if (showCustomUploadDialog) {
    val activeThumbPreview = customThumbPath ?: customDefaultFramePath
    val customThumbBitmap =
      remember(activeThumbPreview, customDialogStatus) {
        activeThumbPreview?.let { p -> BitmapFactory.decodeFile(p)?.asImageBitmap() }
      }
    val customTagsList =
      customTagsText.split(",").map { it.trim().removePrefix("#") }.filter { it.isNotEmpty() }
    val ytAuthorized = youTubeClient.getStatus().isAuthorized

    fun buildImportedVideoItem(): VideoItem {
      val draftId = customDraftId.ifBlank { "upload_${UUID.randomUUID().toString().take(8)}" }
      val vFile = File(requireNotNull(customVideoPath) { "Select a video first." })
      val effectiveTitle = customTitle.trim().ifBlank { MediaHelper.cleanFilenameAsTitle(customVideoName) }
      val cleanTags = customTagsList.ifEmpty { if (customAspectRatio != "16:9") listOf("Shorts") else emptyList() }
      return VideoItem(
        id = draftId,
        title = effectiveTitle,
        description = customDescription.trim(),
        hashtags = cleanTags,
        topic = effectiveTitle,
        mode = "manual_import",
        duration_seconds = customDurationSec.coerceAtLeast(1.0),
        resolution = if (customAspectRatio == "16:9") "1080p" else "720p",
        aspect_ratio = customAspectRatio,
        template_used = "device_upload",
        voice_used = "original",
        language = "en",
        created_at = Instant.now().toString(),
        file_path = vFile.absolutePath,
        thumbnail_path = customDefaultFramePath,
        cover_path = customThumbPath,
        recommended_ist_slot = ChannelRecipes.recommendedIstSlot(customAspectRatio),
        file_size_bytes = vFile.length(),
      )
    }

    AlertDialog(
      onDismissRequest = { if (!customDialogBusy) showCustomUploadDialog = false },
      title = { Text("Upload Own Video to YouTube") },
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
            onClick = { pickOwnVideoLauncher.launch("video/*") },
            enabled = !customDialogBusy,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(
              if (customVideoPath == null) "1. Select Video from Phone"
              else "Change Video (${customDurationSec}s • $customAspectRatio)",
            )
          }

          if (customThumbBitmap != null) {
            Image(
              bitmap = customThumbBitmap,
              contentDescription = "Thumbnail preview",
              contentScale = ContentScale.Crop,
              modifier =
                Modifier.fillMaxWidth()
                  .height(120.dp)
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
              Text(if (customThumbPath == null) "2. Pick Thumb" else "Change Thumb")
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
                  customDialogStatus = "Generating AI thumbnail..."
                  runCatching {
                    val draftId = customDraftId.ifBlank { "upload_${UUID.randomUUID().toString().take(8)}" }
                    customDraftId = draftId
                    val promptHint =
                      customTitle.ifBlank { MediaHelper.cleanFilenameAsTitle(customVideoName) }
                    val (bytes, _) =
                      gemini.generateKeyframeImage(
                        apiKey = gemKey,
                        prompt = "Dramatic YouTube thumbnail artwork for: $promptHint",
                        aspectRatio = customAspectRatio,
                      )
                    val outCover = File(store.coverFile(draftId).parentFile ?: context.filesDir, "${draftId}_cover.jpg")
                    withContext(Dispatchers.IO) { outCover.writeBytes(bytes) }
                    customThumbPath = outCover.absolutePath
                  }.onSuccess {
                    customDialogStatus = "AI thumbnail generated!"
                  }.onFailure { err ->
                    customDialogStatus = "AI thumbnail failed: ${err.message}"
                  }
                  customDialogBusy = false
                }
              },
              enabled = !customDialogBusy && customVideoPath != null,
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
              Spacer(Modifier.width(4.dp))
              Text("AI Thumb")
            }
          }

          OutlinedTextField(
            value = customTitle,
            onValueChange = { customTitle = it },
            label = { Text("YouTube Title") },
            placeholder = { Text("Enter catchy video title or short hint") },
            singleLine = true,
          )
          OutlinedTextField(
            value = customDescription,
            onValueChange = { customDescription = it },
            label = { Text("Description") },
            placeholder = { Text("Write description or use AI Auto-Fill below") },
            minLines = 2,
          )
          OutlinedTextField(
            value = customTagsText,
            onValueChange = { customTagsText = it },
            label = { Text("Hashtags / Tags (comma separated)") },
            singleLine = true,
          )

          OutlinedButton(
            onClick = {
              scope.launch {
                customDialogBusy = true
                customDialogStatus = "Generating SEO Title, Description & Tags..."
                runCatching {
                  val hint = customTitle.ifBlank { MediaHelper.cleanFilenameAsTitle(customVideoName) }
                  aiText.generateMetadataForUploadedVideo(
                    topicOrHint = hint,
                    aspectRatio = customAspectRatio,
                    durationSeconds = customDurationSec.coerceAtLeast(15.0),
                  )
                }.onSuccess { (aiTitle, aiDesc, aiTags) ->
                  customTitle = aiTitle
                  customDescription = aiDesc
                  customTagsText = aiTags.joinToString(", ")
                  customDialogStatus = "AI metadata filled!"
                }.onFailure { err ->
                  customDialogStatus = "AI Auto-Fill error: ${err.message}"
                }
                customDialogBusy = false
              }
            },
            enabled = !customDialogBusy && (customTitle.isNotBlank() || customVideoPath != null),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            Text("AI Auto-Fill Title, Desc & Tags")
          }

          Text("Privacy", style = MaterialTheme.typography.labelMedium)
          Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            listOf("private", "unlisted", "public", "scheduled").forEach { modeOpt ->
              FilterChip(
                selected = customPrivacy == modeOpt,
                onClick = { customPrivacy = modeOpt },
                label = { Text(if (modeOpt == "scheduled") "Peak IST" else modeOpt) },
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = {
                val savedItem = store.upsertVideo(buildImportedVideoItem())
                selectedVideo = savedItem
                refreshLibrary()
                showCustomUploadDialog = false
                isError = false
                statusText = "Saved '${savedItem.title}' to Library!"
              },
              enabled = !customDialogBusy && customVideoPath != null && customTitle.isNotBlank(),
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
        Button(
          onClick = {
            val item = store.upsertVideo(buildImportedVideoItem())
            selectedVideo = item
            refreshLibrary()
            if (!ytAuthorized) {
              showCustomUploadDialog = false
              isError = true
              statusText = "Saved to Library. Connect YouTube in Settings to upload directly."
              return@Button
            }
            showCustomUploadDialog = false
            scope.launch {
              isBusy = true
              isError = false
              statusText = "Uploading '${item.title}' & thumbnail to YouTube..."
              val thumbUploadFile = (item.cover_path ?: item.thumbnail_path)?.let(::File)
              val scheduledIso =
                if (customPrivacy == "scheduled") {
                  YouTubeClient.computeNextPeakIstPublishAtIso(item.aspect_ratio)
                } else null
              val result =
                youTubeClient.uploadShort(
                  videoFile = File(item.file_path),
                  title = item.title,
                  description = item.description,
                  tags = item.hashtags,
                  privacyStatus = if (scheduledIso != null) "private" else customPrivacy,
                  isShort = item.aspect_ratio != "16:9" && item.duration_seconds <= 180.0,
                  thumbnailFile = thumbUploadFile,
                  publishAtIso = scheduledIso,
                )
              result.onSuccess { res ->
                val updated =
                  store.upsertVideo(
                    item.copy(
                      youtube_video_id = res.videoId,
                      youtube_url = res.shortsUrl,
                    )
                  )
                selectedVideo = updated
                refreshLibrary()
                statusText =
                  when {
                    scheduledIso != null -> "Scheduled for ${item.recommended_ist_slot}! ${res.shortsUrl}"
                    res.thumbnailUploaded -> "Uploaded to YouTube with thumbnail! ${res.shortsUrl}"
                    else -> "Uploaded to YouTube! ${res.shortsUrl}"
                  }
              }.onFailure { err ->
                isError = true
                statusText = "Upload error: ${err.message}"
              }
              isBusy = false
            }
          },
          enabled = !customDialogBusy && customVideoPath != null && customTitle.isNotBlank(),
        ) {
          Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text(if (ytAuthorized) "Upload to YouTube" else "Save & Connect YT")
        }
      },
    )
  }
}
