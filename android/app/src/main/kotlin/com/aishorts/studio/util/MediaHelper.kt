package com.aishorts.studio.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

object MediaHelper {

  suspend fun readTextFromUri(context: Context, uri: Uri): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
          ?: error("Could not read selected file.")
      }
    }

  suspend fun encodeImageUriToBase64(context: Context, uri: Uri): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        val rawBytes =
          context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Unable to read selected image.")
        val bitmap =
          BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
            ?: error("Unsupported image format.")

        val maxDim = 1080
        val scale = minOf(maxDim.toFloat() / bitmap.width, maxDim.toFloat() / bitmap.height, 1f)
        val resized =
          if (scale < 1f) {
            Bitmap.createScaledBitmap(
              bitmap,
              (bitmap.width * scale).toInt().coerceAtLeast(1),
              (bitmap.height * scale).toInt().coerceAtLeast(1),
              true,
            )
          } else {
            bitmap
          }

        val outStream = ByteArrayOutputStream()
        resized.compress(Bitmap.CompressFormat.JPEG, 86, outStream)
        if (resized !== bitmap) resized.recycle()
        bitmap.recycle()
        Base64.encodeToString(outStream.toByteArray(), Base64.NO_WRAP)
      }
    }

  suspend fun saveVideoToMovies(context: Context, sourceFile: File): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        require(sourceFile.exists()) { "Video file does not exist." }
        val fileName = sourceFile.name
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          val values =
            ContentValues().apply {
              put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
              put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
              put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/AIShortsStudio")
              put(MediaStore.Video.Media.IS_PENDING, 1)
            }
          val resolver = context.contentResolver
          val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
          val itemUri = resolver.insert(collection, values) ?: error("Failed to create MediaStore row.")
          resolver.openOutputStream(itemUri)?.use { out ->
            sourceFile.inputStream().use { input -> input.copyTo(out) }
          } ?: error("Failed to open MediaStore output stream.")
          values.clear()
          values.put(MediaStore.Video.Media.IS_PENDING, 0)
          resolver.update(itemUri, values, null, null)
          "Movies/AIShortsStudio/$fileName"
        } else {
          @Suppress("DEPRECATION")
          val dir =
            File(
              Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
              "AIShortsStudio",
            ).apply { mkdirs() }
          val dest = File(dir, fileName)
          sourceFile.copyTo(dest, overwrite = true)
          dest.absolutePath
        }
      }
    }

  suspend fun saveImageToPictures(context: Context, sourceFile: File): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        require(sourceFile.exists()) { "Cover image file does not exist." }
        val fileName = sourceFile.name
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          val values =
            ContentValues().apply {
              put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
              put(MediaStore.Images.Media.MIME_TYPE, "image/png")
              put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/AIShortsStudio")
              put(MediaStore.Images.Media.IS_PENDING, 1)
            }
          val resolver = context.contentResolver
          val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
          val itemUri = resolver.insert(collection, values) ?: error("Failed to create MediaStore image row.")
          resolver.openOutputStream(itemUri)?.use { out ->
            sourceFile.inputStream().use { input -> input.copyTo(out) }
          } ?: error("Failed to write cover PNG.")
          values.clear()
          values.put(MediaStore.Images.Media.IS_PENDING, 0)
          resolver.update(itemUri, values, null, null)
          "Pictures/AIShortsStudio/$fileName"
        } else {
          @Suppress("DEPRECATION")
          val dir =
            File(
              Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
              "AIShortsStudio",
            ).apply { mkdirs() }
          val dest = File(dir, fileName)
          sourceFile.copyTo(dest, overwrite = true)
          dest.absolutePath
        }
      }
    }

  fun copyText(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
  }

  fun shareToYouTubeApp(context: Context, videoFile: File, title: String, description: String) {
    val uri: Uri =
      FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", videoFile)
    val shareText = listOf(title, description, "#Shorts").filter { it.isNotBlank() }.joinToString("\n")
    copyText(context, "YouTube Shorts Caption", shareText)

    val baseIntent =
      Intent(Intent.ACTION_SEND).apply {
        type = "video/mp4"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, title.ifBlank { "AI Short" })
        putExtra(Intent.EXTRA_TEXT, shareText)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
    val youtubeIntent = Intent(baseIntent).apply { setPackage("com.google.android.youtube") }
    val resolved = youtubeIntent.resolveActivity(context.packageManager)
    val chooser =
      if (resolved != null) youtubeIntent
      else Intent.createChooser(baseIntent, "Share Short to YouTube")
    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    context.startActivity(chooser)
  }

  fun openUrlInBrowser(context: Context, url: String) {
    val intent =
      Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    context.startActivity(intent)
  }

  fun shareText(context: Context, subject: String, text: String) {
    val intent =
      Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, text)
      }
    val chooser =
      Intent.createChooser(intent, subject).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
    context.startActivity(chooser)
  }

  fun cleanFilenameAsTitle(filename: String?): String {
    val base =
      filename.orEmpty()
        .substringAfterLast('/')
        .substringBeforeLast('.')
        .replace('_', ' ')
        .replace('-', ' ')
        .replace(Regex("\\s+"), " ")
        .trim()
    return if (base.isBlank()) "My YouTube Video" else base.take(70)
  }

  fun resolveDisplayName(context: Context, uri: Uri): String? =
    try {
      context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
      } ?: uri.lastPathSegment
    } catch (_: Exception) {
      uri.lastPathSegment
    }

  suspend fun copyVideoUriToFile(context: Context, uri: Uri, destFile: File): Result<File> =
    withContext(Dispatchers.IO) {
      runCatching {
        destFile.parentFile?.mkdirs()
        context.contentResolver.openInputStream(uri)?.use { input ->
          destFile.outputStream().use { out ->
            input.copyTo(out)
          }
        } ?: error("Could not open selected video.")
        require(destFile.exists() && destFile.length() > 0L) { "Selected video file is empty." }
        destFile
      }
    }

  suspend fun saveImageUriToFile(
    context: Context,
    uri: Uri,
    destFile: File,
    maxDim: Int = 1280,
  ): Result<File> =
    withContext(Dispatchers.IO) {
      runCatching {
        val rawBytes =
          context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Unable to read selected thumbnail image.")
        val bitmap =
          BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
            ?: error("Unsupported thumbnail image format.")
        val scale = minOf(maxDim.toFloat() / bitmap.width, maxDim.toFloat() / bitmap.height, 1f)
        val resized =
          if (scale < 1f) {
            Bitmap.createScaledBitmap(
              bitmap,
              (bitmap.width * scale).toInt().coerceAtLeast(1),
              (bitmap.height * scale).toInt().coerceAtLeast(1),
              true,
            )
          } else {
            bitmap
          }
        destFile.parentFile?.mkdirs()
        destFile.outputStream().use { out ->
          val format =
            if (destFile.name.endsWith(".png", ignoreCase = true)) Bitmap.CompressFormat.PNG
            else Bitmap.CompressFormat.JPEG
          val quality = if (format == Bitmap.CompressFormat.PNG) 100 else 92
          resized.compress(format, quality, out)
        }
        if (resized !== bitmap) resized.recycle()
        bitmap.recycle()
        require(destFile.exists() && destFile.length() > 0L) { "Failed to save thumbnail file." }
        destFile
      }
    }
}
