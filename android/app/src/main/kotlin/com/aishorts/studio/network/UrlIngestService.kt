package com.aishorts.studio.network

import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.TimeUnit

object UrlIngestService {

  private val http =
    OkHttpClient.Builder()
      .connectTimeout(20, TimeUnit.SECONDS)
      .readTimeout(25, TimeUnit.SECONDS)
      .followRedirects(false)
      .build()

  private val githubRepoRegex =
    Regex(
      """^https?://(?:www\.)?github\.com/([A-Za-z0-9._-]+)/([A-Za-z0-9._-]+)(?:/.*)?$""",
      RegexOption.IGNORE_CASE,
    )

  fun isSafePublicUrl(rawUrl: String): Boolean {
    val clean = rawUrl.trim()
    val uri = runCatching { URI(clean) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase() ?: return false
    if (scheme != "http" && scheme != "https") return false
    val host = uri.host?.lowercase()?.trim() ?: return false
    if (host.isBlank() ||
      host == "localhost" ||
      host.endsWith(".local") ||
      host.endsWith(".internal") ||
      host == "[::1]" ||
      host == "::1"
    ) {
      return false
    }
    if (isPrivateIpv4Literal(host) || isPrivateIpv6Literal(host)) {
      return false
    }
    return true
  }

  private fun isPrivateIpv4Literal(host: String): Boolean {
    val parts = host.split(".")
    if (parts.size != 4) return false
    val octets = parts.map { it.toIntOrNull() ?: return false }
    if (octets.any { it !in 0..255 }) return false
    val (a, b) = octets[0] to octets[1]
    return a == 0 ||
      a == 10 ||
      a == 127 ||
      (a == 169 && b == 254) ||
      (a == 172 && b in 16..31) ||
      (a == 192 && b == 168)
  }

  private fun isPrivateIpv6Literal(host: String): Boolean {
    val bare = host.trim('[', ']').lowercase()
    return bare == "::1" ||
      bare == "::" ||
      bare.startsWith("fe80:") ||
      bare.startsWith("fc") ||
      bare.startsWith("fd")
  }

  suspend fun ingestUrl(rawUrl: String): Result<IngestedSource> =
    withContext(Dispatchers.IO) {
      runCatching {
        val clean = rawUrl.trim()
        require(isSafePublicUrl(clean)) { "URL blocked: only public http/https URLs are allowed." }
        val uri = URI(clean)
        val addrs = InetAddress.getAllByName(uri.host)
        require(
          addrs.isNotEmpty() &&
            addrs.none {
              it.isLoopbackAddress ||
                it.isSiteLocalAddress ||
                it.isLinkLocalAddress ||
                it.isAnyLocalAddress ||
                it.isMulticastAddress
            }
        ) {
          "URL resolves to a private network address."
        }

        val ghMatch = githubRepoRegex.matchEntire(clean)
        if (ghMatch != null) {
          val owner = ghMatch.groupValues[1]
          val repo = ghMatch.groupValues[2].removeSuffix(".git")
          return@runCatching fetchGitHubRepo(owner, repo, clean)
        }
        fetchWebPage(clean)
      }
    }

  private fun fetchGitHubRepo(owner: String, repo: String, originalUrl: String): IngestedSource {
    val metaReq =
      Request.Builder()
        .url("https://api.github.com/repos/$owner/$repo")
        .header("Accept", "application/vnd.github+json")
        .header("User-Agent", "AIShortsStudio-Android")
        .get()
        .build()
    var title = "$owner/$repo"
    var desc = ""
    http.newCall(metaReq).execute().use { resp ->
      if (resp.isSuccessful) {
        val obj = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
        val fullName = obj.get("full_name")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
        desc = obj.get("description")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
        val stars = obj.get("stargazers_count")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
        if (fullName.isNotBlank()) title = "$fullName ($stars stars)"
      }
    }

    val readmeReq =
      Request.Builder()
        .url("https://api.github.com/repos/$owner/$repo/readme")
        .header("Accept", "application/vnd.github.raw")
        .header("User-Agent", "AIShortsStudio-Android")
        .get()
        .build()
    val readme =
      http.newCall(readmeReq).execute().use { resp ->
        if (!resp.isSuccessful) "" else resp.body?.string().orEmpty()
      }

    val combined =
      buildString {
        appendLine("GitHub Repository: $title")
        if (desc.isNotBlank()) appendLine("Summary: $desc")
        if (readme.isNotBlank()) {
          appendLine()
          append(cleanMarkdownOrText(readme))
        }
      }.take(6000)

    require(combined.isNotBlank()) { "Could not read repository metadata or README." }
    return IngestedSource(
      url = originalUrl,
      title = title,
      sourceType = "github_repo",
      excerpt = combined,
    )
  }

  private fun fetchWebPage(url: String): IngestedSource {
    val req =
      Request.Builder()
        .url(url)
        .header("User-Agent", "AIShortsStudio-Android/1.0")
        .header("Accept", "text/html,application/xhtml+xml,text/plain;q=0.9")
        .get()
        .build()

    val (contentType, bodyText) =
      http.newCall(req).execute().use { resp ->
        if (resp.isRedirect) {
          error("Redirect blocked for safety. Paste the direct final URL.")
        }
        if (!resp.isSuccessful) {
          error("Could not fetch URL (HTTP ${resp.code}).")
        }
        val ctype = resp.header("Content-Type").orEmpty().lowercase()
        val raw = resp.body?.string()?.take(250_000).orEmpty()
        ctype to raw
      }

    val isHtml = contentType.contains("html") || bodyText.contains("<html", ignoreCase = true)
    val pageTitle =
      if (isHtml) {
        Regex("""<title[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
          .find(bodyText)
          ?.groupValues
          ?.getOrNull(1)
          ?.replace(Regex("\\s+"), " ")
          ?.trim()
          .orEmpty()
          .ifBlank { url }
      } else {
        url
      }

    val stripped =
      if (isHtml) {
        bodyText
          .replace(Regex("""<script\b[^>]*>.*?</script>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
          .replace(Regex("""<style\b[^>]*>.*?</style>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
          .replace(Regex("""<noscript\b[^>]*>.*?</noscript>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), " ")
          .replace(Regex("""<[^>]+>"""), " ")
          .replace("&amp;", "&")
          .replace("&quot;", "\"")
          .replace("&#39;", "'")
          .replace("&lt;", "<")
          .replace("&gt;", ">")
          .replace(Regex("\\s+"), " ")
          .trim()
      } else {
        cleanMarkdownOrText(bodyText)
      }

    require(stripped.length >= 40) { "Page did not contain enough readable text." }
    return IngestedSource(
      url = url,
      title = pageTitle.take(120),
      sourceType = "webpage",
      excerpt = stripped.take(6000),
    )
  }

  private fun cleanMarkdownOrText(text: String): String =
    text
      .replace(Regex("""!\[[^\]]*\]\([^)]+\)"""), "")
      .replace(Regex("""[ \t]+"""), " ")
      .replace(Regex("""\n{3,}"""), "\n\n")
      .trim()
}
