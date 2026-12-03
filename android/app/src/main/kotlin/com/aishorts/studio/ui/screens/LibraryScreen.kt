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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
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

  var showFeedPreviewDialog by remember { mutableStateOf(false) }
  var showExportPackDialog by remember { mutableStateOf(false) }
  var showTranslateDialog by remember { mutableStateOf(false) }
  var selectedLangPair by remember { mutableStateOf(ChannelRecipes.TRANSLATION_LANGUAGES.first()) }
  var translationPack by remember { mutableStateOf<TranslationPack?>(null) }
  var isTranslating by remember { mutableStateOf(false) }

  var pendingStorageAction by remember { mutableStateOf<(() -> Unit)?>(null) }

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
        .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text("On-Device Library (${videos.size})", style = MaterialTheme.typography.titleMedium)
      OutlinedButton(onClick = { refreshLibrary() }, enabled = !isBusy) {
        Icon(Icons.Default.Refresh, contentDescription = null)
        Spacer(Modifier.width(6.dp))
        Text("Refresh")
      }
    }

    if (isBusy) {
      LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }

    if (statusText.isNotEmpty()) {
      Text(
        text = statusText,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.bodySmall,
      )
    }

    if (current != null) {
      Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(current.title, style = MaterialTheme.typography.titleMedium)
          Text(
            "${current.aspect_ratio} • ${current.duration_seconds}s • ${current.resolution} • Theme: ${current.template_used} • ${current.file_size_bytes / 1024} KB",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (current.recommended_ist_slot.isNotBlank()) {
            Text(
              "Peak Upload Slot: ${current.recommended_ist_slot}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.primary,
            )
          }

          val isWide = current.aspect_ratio == "16:9"
          Box(
            modifier = Modifier.fillMaxWidth().height(if (isWide) 220.dp else 340.dp),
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
              Text("Uploaded to YouTube: $ytUrl")
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            OutlinedButton(
              onClick = { runWithStorageCheck(saveSelectedToMovies) },
              enabled = !isBusy,
              modifier = Modifier.weight(1f),
            ) {
              Icon(Icons.Default.Download, contentDescription = null)
              Spacer(Modifier.width(4.dp))
              Text("Save MP4")
            }

            if (current.duration_seconds <= 25.0) {
              OutlinedButton(
                onClick = { showExtendDialog = true },
                enabled = !isBusy,
                modifier = Modifier.weight(1f),
              ) {
                Icon(Icons.Default.Add, contentDescription = null)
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
              modifier = Modifier.weight(1.2f),
            ) {
              Icon(Icons.Default.CloudUpload, contentDescription = null)
              Spacer(Modifier.width(4.dp))
              Text("YouTube")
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
              ) {
                Icon(Icons.Default.Image, contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text("Save Cover PNG")
              }
            }
            OutlinedButton(
              onClick = { showFeedPreviewDialog = true },
              enabled = !isBusy,
            ) {
              Text("Cover & Feed")
            }
            OutlinedButton(
              onClick = {
                translationPack = null
                showTranslateDialog = true
              },
              enabled = !isBusy,
            ) {
              Icon(Icons.Default.Translate, contentDescription = null)
              Spacer(Modifier.width(4.dp))
              Text("Translate / SRT")
            }
            OutlinedButton(
              onClick = { showExportPackDialog = true },
              enabled = !isBusy,
            ) {
              Icon(Icons.Default.Share, contentDescription = null)
              Spacer(Modifier.width(4.dp))
              Text("Upload Package")
            }
          }
        }
      }
    } else {
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
      ) {
        Text(
          "No videos yet. Go to Studio to generate your first Short or 16:9 video online.",
          modifier = Modifier.padding(16.dp),
          style = MaterialTheme.typography.bodyMedium,
        )
      }
    }

    videos.forEach { item ->
      val isSelected = item.id == current?.id
      Card(
        modifier = Modifier.fillMaxWidth().clickable { selectedVideo = item },
        colors =
          CardDefaults.cardColors(
            containerColor =
              if (isSelected) MaterialTheme.colorScheme.secondaryContainer
              else MaterialTheme.colorScheme.surfaceVariant,
          ),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(12.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(item.title, style = MaterialTheme.typography.titleSmall)
            Text(
              "${item.aspect_ratio} • ${item.duration_seconds}s • ${item.resolution} • ${item.template_used}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          IconButton(
            onClick = {
              item.cover_path?.let { File(it).delete() }
              store.deleteVideo(item.id)
              statusText = "Deleted ${item.title}"
              refreshLibrary()
            }
          ) {
            Icon(Icons.Default.Delete, contentDescription = "Delete")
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

                val hasThumb =
                  withContext(Dispatchers.IO) {
                    VideoUtil.extractThumbnail(outFile, thumbFile)
                  }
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
                val dur =
                  withContext(Dispatchers.IO) {
                    VideoUtil.measureDurationSeconds(outFile)
                  }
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
          Text(
            "SEO Score: $preflightScore/100 • Slot: $istSlot",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
          )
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
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("private", "unlisted", "public").forEach { modeOpt ->
              FilterChip(
                selected = uploadPrivacy == modeOpt,
                onClick = { uploadPrivacy = modeOpt },
                label = { Text(modeOpt) },
              )
            }
          }
          Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = reviewedFacts, onCheckedChange = { reviewedFacts = it })
            Text("Reviewed title, facts & source credits", style = MaterialTheme.typography.bodySmall)
          }
          Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = reviewedRights, onCheckedChange = { reviewedRights = it })
            Text("Audio, visuals & policy compliance OK", style = MaterialTheme.typography.bodySmall)
          }
          Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
              checked = reviewedSyntheticDisclosure,
              onCheckedChange = { reviewedSyntheticDisclosure = it },
            )
            Text(
              "Will check YouTube 'Altered/synthetic content' flag if needed",
              style = MaterialTheme.typography.bodySmall,
            )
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
            Icon(Icons.Default.Share, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Fallback: Share to YouTube App")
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
              statusText = "Uploading MP4 directly to YouTube Data API v3..."
              val result =
                youTubeClient.uploadShort(
                  videoFile = File(current.file_path),
                  title = uploadTitle,
                  description = uploadDescription,
                  tags = tagsList,
                  privacyStatus = uploadPrivacy,
                  isShort = current.aspect_ratio != "16:9",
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
                statusText = "Uploaded! ${res.shortsUrl}"
              }.onFailure { err ->
                isError = true
                statusText = "YouTube upload error: ${err.message}"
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

  if (showFeedPreviewDialog && current != null) {
    val previewPath = current.cover_path ?: current.thumbnail_path
    val coverBitmap = remember(previewPath) {
      previewPath?.let { path -> BitmapFactory.decodeFile(path)?.asImageBitmap() }
    }
    val channelName = preferences.getYouTubeChannelTitle().ifBlank { preferences.getBrandLabel() }
    AlertDialog(
      onDismissRequest = { showFeedPreviewDialog = false },
      title = { Text("Cover PNG & Feed Simulator") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          if (coverBitmap != null) {
            Image(
              bitmap = coverBitmap,
              contentDescription = "Generated Cover PNG",
              contentScale = ContentScale.Fit,
              modifier = Modifier.fillMaxWidth().height(210.dp),
            )
          }
          listOf(true to "Dark Feed", false to "Light Feed").forEach { (isDark, label) ->
            val bg = if (isDark) Color(0xFF0F0F0F) else Color(0xFFF9F9F9)
            val fg = if (isDark) Color.White else Color(0xFF0F0F0F)
            val sub = if (isDark) Color(0xFFAAAAAA) else Color(0xFF606060)
            Column(
              modifier = Modifier.fillMaxWidth().background(bg).padding(10.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(label, style = MaterialTheme.typography.labelSmall, color = sub)
              Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val isWideCard = current.aspect_ratio == "16:9"
                Box(
                  modifier =
                    if (isWideCard) Modifier.width(120.dp).height(68.dp).background(Color.DarkGray)
                    else Modifier.width(64.dp).height(112.dp).background(Color.DarkGray),
                  contentAlignment = Alignment.Center,
                ) {
                  if (coverBitmap != null) {
                    Image(
                      bitmap = coverBitmap,
                      contentDescription = null,
                      contentScale = ContentScale.Crop,
                      modifier = Modifier.fillMaxSize(),
                    )
                  } else {
                    Text(current.aspect_ratio, color = Color.White, style = MaterialTheme.typography.labelSmall)
                  }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                  Text(
                    current.title,
                    color = fg,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 3,
                  )
                  Text("$channelName • ${current.duration_seconds}s", color = sub, style = MaterialTheme.typography.bodySmall)
                }
              }
            }
          }
        }
      },
      confirmButton = {
        Button(
          onClick = {
            showFeedPreviewDialog = false
            runWithStorageCheck(saveCoverToPictures)
          },
          enabled = previewPath != null,
        ) {
          Text("Save Cover PNG")
        }
      },
      dismissButton = {
        TextButton(onClick = { showFeedPreviewDialog = false }) { Text("Close") }
      },
    )
  }

  if (showExportPackDialog && current != null) {
    val packText =
      remember(current.id, current.youtube_url, current.facebook_caption, current.pinned_comment) {
        ChannelRecipes.formatMultiPlatformPack(current)
      }
    val pinnedText =
      current.pinned_comment.ifBlank {
        "What's your theory about ${current.topic}? A) Real history B) Unexplained mystery"
      }
    AlertDialog(
      onDismissRequest = { showExportPackDialog = false },
      title = { Text("Viral Upload Package") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
          OutlinedButton(
            onClick = {
              MediaHelper.copyText(context, "Pinned Comment", pinnedText)
              statusText = "Copied A/B Pinned Comment!"
            },
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Default.ContentCopy, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Copy A/B Pinned Comment")
          }
          OutlinedTextField(
            value = packText,
            onValueChange = {},
            readOnly = true,
            minLines = 6,
            maxLines = 11,
          )
        }
      },
      confirmButton = {
        Button(
          onClick = {
            MediaHelper.copyText(context, "Multi-Platform Captions", packText)
            statusText = "Copied full upload package!"
            showExportPackDialog = false
          }
        ) {
          Icon(Icons.Default.ContentCopy, contentDescription = null)
          Spacer(Modifier.width(4.dp))
          Text("Copy Package")
        }
      },
      dismissButton = {
        TextButton(
          onClick = {
            MediaHelper.shareText(context, current.title, packText)
            showExportPackDialog = false
          }
        ) {
          Text("Share Text")
        }
      },
    )
  }

  if (showTranslateDialog && current != null) {
    AlertDialog(
      onDismissRequest = { showTranslateDialog = false },
      title = { Text("Localization & .SRT Captions") },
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
            Text(if (isTranslating) "Translating..." else "Translate to ${selectedLangPair.second}")
          }
          translationPack?.let { pack ->
            Text("Title: ${pack.title}", style = MaterialTheme.typography.titleSmall)
            Text("Desc: ${pack.description}", style = MaterialTheme.typography.bodySmall)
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
              Text("Copy .SRT Subtitles")
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showTranslateDialog = false }) { Text("Done") }
      },
    )
  }
}
