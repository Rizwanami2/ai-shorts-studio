package com.aishorts.studio.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.aishorts.studio.network.AppUpdateInfo
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

object GitHubUpdater {

  private val http =
    OkHttpClient.Builder()
      .connectTimeout(25, TimeUnit.SECONDS)
      .readTimeout(180, TimeUnit.SECONDS)
      .build()

  fun normalizeRepoSlug(rawInput: String): String? {
    val trimmed = rawInput.trim()
    if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
    val isGitHubUrl =
      trimmed.startsWith("https://", ignoreCase = true) ||
        trimmed.startsWith("http://", ignoreCase = true) ||
        trimmed.startsWith("github.com/", ignoreCase = true) ||
        trimmed.startsWith("www.github.com/", ignoreCase = true)
    val withoutProtocol =
      trimmed
        .substringBefore("?")
        .substringBefore("#")
        .removePrefix("https://")
        .removePrefix("http://")
        .removePrefix("www.")
        .removePrefix("github.com/")
        .trim('/')
    val parts = withoutProtocol.split("/").filter { it.isNotBlank() }
    if (parts.size < 2 || (!isGitHubUrl && parts.size != 2)) return null
    val owner = parts[0].trim()
    val repo = parts[1].removeSuffix(".git").trim()
    val slugRegex = Regex("^[A-Za-z0-9._-]+$")
    if (!slugRegex.matches(owner) || !slugRegex.matches(repo)) return null
    return "$owner/$repo"
  }

  fun compareVersions(latestRaw: String, currentRaw: String): Int {
    val (latestCore, latestPre) = parseVersion(latestRaw)
    val (currentCore, currentPre) = parseVersion(currentRaw)
    val maxLen = maxOf(latestCore.size, currentCore.size)
    for (i in 0 until maxLen) {
      val a = latestCore.getOrElse(i) { 0 }
      val b = currentCore.getOrElse(i) { 0 }
      if (a != b) return a.compareTo(b)
    }
    return when {
      latestPre == null && currentPre != null -> 1
      latestPre != null && currentPre == null -> -1
      latestPre != null && currentPre != null -> latestPre.compareTo(currentPre, ignoreCase = true)
      else -> 0
    }
  }

  private fun parseVersion(raw: String): Pair<List<Int>, String?> {
    val clean = raw.trim().removePrefix("v").removePrefix("V")
    val coreStr = clean.substringBefore("-").substringBefore("+")
    val preStr =
      if (clean.contains("-")) clean.substringAfter("-").substringBefore("+").ifBlank { null }
      else null
    val nums = coreStr.split(".").map { seg -> seg.filter { it.isDigit() }.toIntOrNull() ?: 0 }
    return nums to preStr
  }

  suspend fun checkLatestRelease(
    repoInput: String,
    currentVersion: String,
  ): Result<AppUpdateInfo> =
    withContext(Dispatchers.IO) {
      runCatching {
        val slug =
          normalizeRepoSlug(repoInput)
            ?: error("Enter a valid GitHub repo (e.g. username/ai-shorts-studio).")
        val url = "https://api.github.com/repos/$slug/releases/latest"
        val req =
          Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "AIShortsStudio-Android")
            .get()
            .build()

        val raw =
          http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (resp.code == 404) {
              error(
                "No published Release found yet for $slug. Create a GitHub Release with an .apk file attached.",
              )
            }
            if (!resp.isSuccessful) {
              error("GitHub check failed (HTTP ${resp.code}): ${body.take(180)}")
            }
            body
          }

        val root = JsonParser.parseString(raw).asJsonObject
        val tagName = root.optString("tag_name").ifBlank { "0.0.0" }
        val cleanLatest = tagName.removePrefix("v").removePrefix("V")
        val releaseName = root.optString("name").ifBlank { tagName }
        val notes = root.optString("body").ifBlank { "No release notes provided." }
        val htmlUrl = root.optString("html_url").ifBlank { "https://github.com/$slug/releases" }

        var apkName: String? = null
        var apkDownloadUrl: String? = null
        var apkSize = 0L

        if (root.has("assets") && root.get("assets").isJsonArray) {
          val assets = root.getAsJsonArray("assets")
          for (elem in assets) {
            if (!elem.isJsonObject) continue
            val asset = elem.asJsonObject
            val name = asset.optString("name")
            val dl = asset.optString("browser_download_url")
            if (name.endsWith(".apk", ignoreCase = true) && dl.isNotBlank()) {
              apkName = name
              apkDownloadUrl = dl
              apkSize = asset.optLong("size", 0L)
              break
            }
          }
        }

        val newer = compareVersions(tagName, currentVersion) > 0
        AppUpdateInfo(
          repoSlug = slug,
          currentVersion = currentVersion,
          latestVersion = cleanLatest,
          tagName = tagName,
          releaseName = releaseName,
          releaseNotes = notes,
          apkName = apkName,
          apkDownloadUrl = apkDownloadUrl,
          apkSizeBytes = apkSize,
          htmlUrl = htmlUrl,
          isUpdateAvailable = newer,
        )
      }
    }

  suspend fun downloadApk(
    context: Context,
    downloadUrl: String,
    fileName: String?,
    onProgress: (Int) -> Unit,
  ): Result<File> =
    withContext(Dispatchers.IO) {
      runCatching {
        require(downloadUrl.startsWith("https://")) { "Update URL must use HTTPS." }
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        updatesDir.listFiles()?.forEach { it.delete() }
        val safeName =
          (fileName ?: "ai-shorts-studio-update.apk")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
        val destFile = File(updatesDir, safeName)

        val req =
          Request.Builder()
            .url(downloadUrl)
            .header("Accept", "application/octet-stream")
            .header("User-Agent", "AIShortsStudio-Android")
            .get()
            .build()

        http.newCall(req).execute().use { resp ->
          if (!resp.isSuccessful) {
            error("APK download failed (HTTP ${resp.code}).")
          }
          val body = resp.body ?: error("Empty APK download body.")
          val total = body.contentLength()
          var copied = 0L
          var lastPct = -1
          body.byteStream().use { input ->
            FileOutputStream(destFile).use { output ->
              val buf = ByteArray(8192)
              while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                output.write(buf, 0, read)
                copied += read
                if (total > 0) {
                  val pct = ((copied * 100L) / total).toInt().coerceIn(0, 100)
                  if (pct != lastPct) {
                    lastPct = pct
                    onProgress(pct)
                  }
                }
              }
            }
          }
        }
        require(destFile.exists() && destFile.length() > 100_000L) {
          "Downloaded file is not a valid APK."
        }
        onProgress(100)
        destFile
      }
    }

  fun canInstallPackages(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      context.packageManager.canRequestPackageInstalls()
    } else {
      true
    }
  }

  fun openInstallPermissionSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val intent =
        Intent(
          Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
          Uri.parse("package:${context.packageName}"),
        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
      context.startActivity(intent)
    }
  }

  fun launchApkInstaller(context: Context, apkFile: File): Result<Unit> =
    runCatching {
      require(apkFile.exists()) { "Downloaded APK not found." }
      val apkUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
      val intent =
        Intent(Intent.ACTION_VIEW).apply {
          setDataAndType(apkUri, "application/vnd.android.package-archive")
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      context.startActivity(intent)
    }

  private fun com.google.gson.JsonObject.optString(key: String): String {
    if (!has(key)) return ""
    val el = get(key)
    return if (el == null || el.isJsonNull) "" else el.asString.trim()
  }

  private fun com.google.gson.JsonObject.optLong(key: String, fallback: Long): Long {
    if (!has(key)) return fallback
    val el = get(key)
    return if (el == null || el.isJsonNull) fallback else runCatching { el.asLong }.getOrDefault(fallback)
  }
}
