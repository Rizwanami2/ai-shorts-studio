package com.aishorts.studio.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.aishorts.studio.network.AppUpdateInfo
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.URI
import java.security.MessageDigest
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

  fun isAllowedDownloadUrl(rawUrl: String): Boolean {
    val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
    if (!uri.scheme.equals("https", ignoreCase = true)) return false
    val host = uri.host?.lowercase()?.trim() ?: return false
    return isAllowedGitHubHost(host)
  }

  private fun isAllowedGitHubHost(host: String): Boolean =
    host == "github.com" ||
      host.endsWith(".github.com") ||
      host == "githubusercontent.com" ||
      host.endsWith(".githubusercontent.com")

  fun parseAssetDigest(rawDigest: String?): String? {
    val clean =
      rawDigest
        ?.trim()
        ?.removePrefix("sha256:")
        ?.removePrefix("SHA256:")
        ?.lowercase()
        ?: return null
    return clean.takeIf { Regex("^[0-9a-f]{64}$").matches(it) }
  }

  fun computeFileSha256(file: File): String {
    val md = MessageDigest.getInstance("SHA-256")
    val buf = ByteArray(8192)
    FileInputStream(file).use { fis ->
      while (true) {
        val read = fis.read(buf)
        if (read <= 0) break
        md.update(buf, 0, read)
      }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
  }

  fun verifySha256(file: File, expectedHex: String): Boolean {
    val normalized = parseAssetDigest(expectedHex) ?: return false
    return file.exists() && computeFileSha256(file).equals(normalized, ignoreCase = true)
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
        var apkSha256: String? = null

        if (root.has("assets") && root.get("assets").isJsonArray) {
          val assets = root.getAsJsonArray("assets")
          for (elem in assets) {
            if (!elem.isJsonObject) continue
            val asset = elem.asJsonObject
            val name = asset.optString("name")
            val dl = asset.optString("browser_download_url")
            if (name.endsWith(".apk", ignoreCase = true) && isAllowedDownloadUrl(dl)) {
              val isPreferredRelease = !name.contains("unsigned", ignoreCase = true)
              if (apkDownloadUrl == null || isPreferredRelease) {
                apkName = name
                apkDownloadUrl = dl
                apkSize = asset.optLong("size", 0L)
                apkSha256 = parseAssetDigest(asset.optString("digest"))
                if (isPreferredRelease && !name.contains("debug", ignoreCase = true)) break
              }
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
          apkSha256 = apkSha256,
          htmlUrl = htmlUrl,
          isUpdateAvailable = newer,
        )
      }
    }

  suspend fun downloadApk(
    context: Context,
    downloadUrl: String,
    fileName: String?,
    expectedSha256: String? = null,
    onProgress: (Int) -> Unit,
  ): Result<File> =
    withContext(Dispatchers.IO) {
      runCatching {
        require(isAllowedDownloadUrl(downloadUrl)) {
          "Blocked unsafe update URL: only official GitHub HTTPS downloads are allowed."
        }
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        updatesDir.listFiles()?.forEach { it.delete() }

        val safeName =
          (fileName ?: "ai-shorts-studio-update.apk")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
        val partFile = File(updatesDir, "$safeName.part")
        val destFile = File(updatesDir, safeName)

        try {
          val req =
            Request.Builder()
              .url(downloadUrl)
              .header("Accept", "application/octet-stream")
              .header("User-Agent", "AIShortsStudio-Android")
              .get()
              .build()

          http.newCall(req).execute().use { resp ->
            val finalHost = resp.request.url.host.lowercase()
            require(resp.request.isHttps && isAllowedGitHubHost(finalHost)) {
              "Blocked unsafe redirect host: $finalHost"
            }
            if (!resp.isSuccessful) {
              error("APK download failed (HTTP ${resp.code}).")
            }
            val body = resp.body ?: error("Empty APK download body.")
            val total = body.contentLength()
            var copied = 0L
            var lastPct = -1
            body.byteStream().use { input ->
              FileOutputStream(partFile).use { output ->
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

          require(partFile.exists() && partFile.length() > 100_000L && hasApkZipHeader(partFile)) {
            "Downloaded file is corrupted or not a valid Android APK."
          }

          if (!expectedSha256.isNullOrBlank()) {
            val actual = computeFileSha256(partFile)
            require(actual.equals(expectedSha256.trim(), ignoreCase = true)) {
              "SHA-256 verification failed! Downloaded APK may be tampered or corrupted."
            }
          }

          verifyApkCompatibility(context, partFile).getOrThrow()

          if (destFile.exists()) destFile.delete()
          check(partFile.renameTo(destFile)) { "Failed to finalize verified update APK." }
          onProgress(100)
          destFile
        } catch (t: Throwable) {
          partFile.delete()
          destFile.delete()
          throw t
        }
      }
    }

  private fun hasApkZipHeader(file: File): Boolean {
    val header = ByteArray(4)
    return try {
      FileInputStream(file).use { it.read(header) == 4 } &&
        header[0] == 0x50.toByte() &&
        header[1] == 0x4B.toByte() &&
        header[2] == 0x03.toByte() &&
        header[3] == 0x04.toByte()
    } catch (_: Exception) {
      false
    }
  }

  fun verifyApkCompatibility(context: Context, apkFile: File): Result<Unit> =
    runCatching {
      val pm = context.packageManager
      val archiveInfo =
        getArchivePackageInfo(pm, apkFile.absolutePath)
          ?: error("Unreadable APK archive.")

      require(archiveInfo.packageName == context.packageName) {
        "APK package mismatch (${archiveInfo.packageName} != ${context.packageName})."
      }

      val installedInfo = getInstalledPackageInfo(pm, context.packageName)
      if (installedInfo != null) {
        val currentCode = PackageInfoCompat.getLongVersionCode(installedInfo)
        val newCode = PackageInfoCompat.getLongVersionCode(archiveInfo)
        require(newCode >= currentCode) {
          "Downgrade blocked (installed code $currentCode > APK code $newCode)."
        }

        val installedCerts = extractCertHashes(installedInfo)
        val archiveCerts = extractCertHashes(archiveInfo)
        if (installedCerts.isNotEmpty() && archiveCerts.isNotEmpty()) {
          require(installedCerts.intersect(archiveCerts).isNotEmpty()) {
            "App signature changed (e.g. old Debug APK -> signed Release APK). Uninstall the old app once, then install ${apkFile.name}; future updates will install automatically."
          }
        }
      }
    }

  private fun getArchivePackageInfo(pm: PackageManager, apkPath: String): PackageInfo? {
    val flags =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
      else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      pm.getPackageArchiveInfo(apkPath, PackageManager.PackageInfoFlags.of(flags.toLong()))
    } else {
      @Suppress("DEPRECATION")
      pm.getPackageArchiveInfo(apkPath, flags)
    }
  }

  private fun getInstalledPackageInfo(pm: PackageManager, packageName: String): PackageInfo? {
    val flags =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
      else @Suppress("DEPRECATION") PackageManager.GET_SIGNATURES
    return runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
      } else {
        @Suppress("DEPRECATION")
        pm.getPackageInfo(packageName, flags)
      }
    }.getOrNull()
  }

  private fun extractCertHashes(info: PackageInfo): Set<String> {
    val signatures =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        info.signingInfo?.apkContentsSigners
      } else {
        @Suppress("DEPRECATION")
        info.signatures
      } ?: return emptySet()
    val md = MessageDigest.getInstance("SHA-256")
    return signatures.map { sig ->
      md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
    }.toSet()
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
      verifyApkCompatibility(context, apkFile).getOrThrow()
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
