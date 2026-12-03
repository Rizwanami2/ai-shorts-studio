package com.aishorts.studio.network

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.aishorts.studio.data.AppPreferences
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.TimeUnit

class YouTubeClient(private val preferences: AppPreferences) {

  private val jsonMedia = "application/json; charset=utf-8".toMediaType()
  private val http =
    OkHttpClient.Builder()
      .connectTimeout(30, TimeUnit.SECONDS)
      .readTimeout(300, TimeUnit.SECONDS)
      .writeTimeout(300, TimeUnit.SECONDS)
      .build()

  companion object {
    private const val OAUTH_AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"
    private const val OAUTH_TOKEN_URL = "https://oauth2.googleapis.com/token"
    private const val YT_CHANNELS_URL =
      "https://www.googleapis.com/youtube/v3/channels?part=snippet&mine=true"
    private const val YT_UPLOAD_URL =
      "https://www.googleapis.com/upload/youtube/v3/videos?uploadType=resumable&part=snippet,status"
    private const val YT_THUMBNAIL_UPLOAD_BASE =
      "https://www.googleapis.com/upload/youtube/v3/thumbnails/set"
    private const val YT_API_BASE = "https://www.googleapis.com/youtube/v3"
    private const val SCOPES =
      "https://www.googleapis.com/auth/youtube.upload https://www.googleapis.com/auth/youtube.readonly https://www.googleapis.com/auth/youtube.force-ssl"

    fun buildUploadDescription(
      description: String,
      hashtags: List<String>,
      title: String,
      isShort: Boolean,
    ): String {
      val base = description.trim()
      val cleanTags =
        hashtags
          .map { it.trim().removePrefix("#").replace(Regex("\\s+"), "") }
          .filter { it.isNotEmpty() }
          .distinctBy { it.lowercase() }
      val allTags =
        if (isShort && cleanTags.none { it.equals("Shorts", ignoreCase = true) }) {
          listOf("Shorts") + cleanTags
        } else {
          cleanTags
        }
      val existingLower = (base + "\n" + title).lowercase()
      val missingHashLine =
        allTags
          .map { "#$it" }
          .filter { tag -> !existingLower.contains(tag.lowercase()) }
          .take(8)
          .joinToString(" ")
      return listOf(base, missingHashLine)
        .filter { it.isNotBlank() }
        .joinToString("\n\n")
        .take(5000)
    }

    /**
     * Computes an upcoming YouTube scheduled publishAt UTC timestamp matching Peak IST slots:
     * - 5:30 AM IST = 00:00 UTC (Shorts / vertical)
     * - 6:30 AM IST = 01:00 UTC (16:9 widescreen)
     * Ensures at least 30 minutes lead time per YouTube Data API requirements.
     */
    fun computeNextPeakIstPublishAtIso(
      aspectRatio: String,
      nowUtc: Instant = Instant.now(),
      dayOffset: Int = 0,
    ): String {
      val utcHour = if (aspectRatio == "16:9") 1 else 0
      val zdtNow = nowUtc.atZone(ZoneOffset.UTC)
      var candidate =
        ZonedDateTime.of(
          zdtNow.year,
          zdtNow.monthValue,
          zdtNow.dayOfMonth,
          utcHour,
          0,
          0,
          0,
          ZoneOffset.UTC,
        )
      if (!candidate.toInstant().isAfter(nowUtc.plus(30, ChronoUnit.MINUTES))) {
        candidate = candidate.plusDays(1)
      }
      if (dayOffset > 0) {
        candidate = candidate.plusDays(dayOffset.toLong())
      }
      return candidate.toInstant().toString()
    }

    fun defaultScheduleDateAndTime(
      nowInstant: Instant = Instant.now(),
      zoneId: ZoneId = ZoneId.systemDefault(),
    ): Triple<Long, Int, Int> {
      val future = nowInstant.plus(2, ChronoUnit.HOURS).atZone(zoneId)
      val roundedMin = ((future.minute + 14) / 15) * 15
      val normalized =
        if (roundedMin >= 60) future.plusHours(1).withMinute(0)
        else future.withMinute(roundedMin)
      val utcMidnightMillis = normalized.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
      return Triple(utcMidnightMillis, normalized.hour, normalized.minute)
    }

    fun computeCustomPublishAtIso(
      selectedDateUtcMillis: Long,
      hour24: Int,
      minute: Int,
      zoneId: ZoneId = ZoneId.systemDefault(),
      nowInstant: Instant = Instant.now(),
    ): String {
      val localDate = Instant.ofEpochMilli(selectedDateUtcMillis).atZone(ZoneOffset.UTC).toLocalDate()
      val localTime = LocalTime.of(hour24.coerceIn(0, 23), minute.coerceIn(0, 59))
      val targetInstant = ZonedDateTime.of(localDate, localTime, zoneId).toInstant()
      require(targetInstant.isAfter(nowInstant.plus(5, ChronoUnit.MINUTES))) {
        "Scheduled time must be at least 5 minutes in the future."
      }
      return targetInstant.toString()
    }

    fun computeStaggeredPublishAtIso(
      baseUtcIso: String,
      index: Int,
      staggerHours: Int,
    ): String {
      val base = Instant.parse(baseUtcIso)
      val offsetHours = index.toLong().coerceAtLeast(0L) * staggerHours.coerceAtLeast(0).toLong()
      return base.plus(offsetHours, ChronoUnit.HOURS).toString()
    }

    fun formatLocalScheduleLabel(
      utcIso: String?,
      zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
      val clean = utcIso?.trim()?.takeIf { it.isNotEmpty() } ?: return "Pick Date & Time"
      return try {
        val zdt = Instant.parse(clean).atZone(zoneId)
        DateTimeFormatter.ofPattern("MMM d, h:mm a", Locale.US).format(zdt)
      } catch (_: Exception) {
        clean
      }
    }

    fun resolvePublishAtIso(
      privacyMode: String,
      aspectRatio: String,
      customScheduleIso: String?,
      index: Int = 0,
      staggerHours: Int = 0,
      nowUtc: Instant = Instant.now(),
    ): String? =
      when (privacyMode) {
        "scheduled" -> {
          val base = computeNextPeakIstPublishAtIso(aspectRatio, nowUtc = nowUtc, dayOffset = 0)
          computeStaggeredPublishAtIso(base, index = index, staggerHours = staggerHours)
        }
        "custom_schedule" -> {
          val baseIso = requireNotNull(customScheduleIso?.takeIf { it.isNotBlank() }) {
            "Pick a schedule date & time first."
          }
          computeStaggeredPublishAtIso(baseIso, index = index, staggerHours = staggerHours)
        }
        else -> null
      }

    fun computeMedian(values: List<Long>): Long {
      if (values.isEmpty()) return 0L
      val sorted = values.sorted()
      val mid = sorted.size / 2
      return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2L
    }

    fun parseClientSecrets(rawJson: String): YouTubeClientConfig {
      val parsed =
        try {
          JsonParser.parseString(rawJson)
        } catch (e: Exception) {
          throw IllegalArgumentException("Invalid JSON format in client_secrets.json", e)
        }
      if (!parsed.isJsonObject) {
        throw IllegalArgumentException("Invalid OAuth JSON: expected JSON object.")
      }
      val root = parsed.asJsonObject
      val inner =
        when {
          root.has("installed") && root.get("installed").isJsonObject -> root.getAsJsonObject("installed")
          root.has("web") && root.get("web").isJsonObject -> root.getAsJsonObject("web")
          else ->
            throw IllegalArgumentException(
              "Invalid OAuth JSON: expected 'installed' or 'web' credentials block."
            )
        }
      val clientId =
        if (inner.has("client_id") && !inner.get("client_id").isJsonNull) {
          inner.get("client_id").asString.trim()
        } else {
          ""
        }
      require(clientId.isNotEmpty()) { "Missing client_id in OAuth JSON." }
      val secret =
        if (inner.has("client_secret") && !inner.get("client_secret").isJsonNull) {
          inner.get("client_secret").asString.trim().takeIf { it.isNotEmpty() }
        } else {
          null
        }
      return YouTubeClientConfig(clientId = clientId, clientSecret = secret)
    }
  }

  fun getStatus(): YouTubeStatus {
    val secretsRaw = preferences.getYouTubeClientSecretsJson()
    val hasSecrets =
      secretsRaw.isNotEmpty() && runCatching { parseClientSecrets(secretsRaw) }.isSuccess
    val hasToken =
      preferences.getYouTubeAccessToken().isNotEmpty() ||
        preferences.getYouTubeRefreshToken().isNotEmpty()
    val channel = preferences.getYouTubeChannelTitle().takeIf { it.isNotBlank() }
    return YouTubeStatus(
      hasClientSecrets = hasSecrets,
      isAuthorized = hasSecrets && hasToken,
      channelTitle = channel,
    )
  }

  fun saveClientSecrets(rawJson: String) {
    parseClientSecrets(rawJson)
    preferences.setYouTubeClientSecretsJson(rawJson)
  }

  suspend fun connectYouTubeAccount(context: Context): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        val cfg = parseClientSecrets(preferences.getYouTubeClientSecretsJson())
        val codeVerifier = randomUrlSafe(48)
        val challenge = sha256Base64Url(codeVerifier)
        val state = randomUrlSafe(24)

        val serverSocket = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        serverSocket.soTimeout = 180_000
        val redirectUri = "http://127.0.0.1:${serverSocket.localPort}"

        val authUrl =
          buildString {
            append(OAUTH_AUTH_URL)
            append("?response_type=code")
            append("&client_id=").append(urlEnc(cfg.clientId))
            append("&redirect_uri=").append(urlEnc(redirectUri))
            append("&scope=").append(urlEnc(SCOPES))
            append("&state=").append(urlEnc(state))
            append("&code_challenge=").append(urlEnc(challenge))
            append("&code_challenge_method=S256")
            append("&access_type=offline")
            append("&prompt=consent")
          }

        serverSocket.use { server ->
          val browserIntent =
            Intent(Intent.ACTION_VIEW, Uri.parse(authUrl)).apply {
              addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
          context.startActivity(browserIntent)

          val socket = server.accept()
          socket.use { conn ->
            val reader = BufferedReader(InputStreamReader(conn.getInputStream()))
            val requestLine = reader.readLine() ?: error("Empty OAuth callback request.")
            val pathPart = requestLine.split(" ").getOrNull(1).orEmpty()
            val queryParams = parseQuery(pathPart.substringAfter("?", ""))

            val callbackError = queryParams["error"]
            if (!callbackError.isNullOrBlank()) {
              writeHtmlResponse(
                conn,
                "<h2>Authorization Cancelled</h2><p>$callbackError</p>",
              )
              error("Google sign-in returned: $callbackError")
            }

            require(queryParams["state"] == state) { "OAuth state mismatch." }
            val authCode = queryParams["code"] ?: error("Missing OAuth authorization code.")

            writeHtmlResponse(
              conn,
              "<h2>YouTube Connected!</h2><p>Return to AI Shorts Studio.</p>",
            )

            exchangeCodeForTokens(
              cfg = cfg,
              code = authCode,
              redirectUri = redirectUri,
              codeVerifier = codeVerifier,
            )
          }
        }

        val channel = fetchChannelTitle() ?: "Connected"
        preferences.saveYouTubeTokens(
          accessToken = preferences.getYouTubeAccessToken(),
          refreshToken = preferences.getYouTubeRefreshToken(),
          expiresAtMs = preferences.getYouTubeTokenExpiryMs(),
          channelTitle = channel,
        )
        channel
      }
    }

  suspend fun uploadShort(
    videoFile: File,
    title: String,
    description: String,
    tags: List<String>,
    privacyStatus: String,
    isShort: Boolean = true,
    thumbnailFile: File? = null,
    publishAtIso: String? = null,
  ): Result<YouTubeUploadResult> =
    withContext(Dispatchers.IO) {
      runCatching {
        require(videoFile.exists()) { "Generated MP4 file not found." }
        val accessToken = ensureValidAccessToken()

        val cleanTags =
          tags.map { it.trim().removePrefix("#") }.filter { it.isNotEmpty() }.toMutableList()
        if (isShort && cleanTags.none { it.equals("Shorts", ignoreCase = true) }) {
          cleanTags.add(0, "Shorts")
        }

        val finalDesc = buildUploadDescription(description, cleanTags, title, isShort)
        val cleanPublishAt = publishAtIso?.trim()?.takeIf { it.isNotEmpty() }
        val effectivePrivacy =
          if (cleanPublishAt != null) "private"
          else privacyStatus

        val metadata =
          JSONObject().apply {
            put(
              "snippet",
              JSONObject().apply {
                put("title", title.trim().take(100))
                put("description", finalDesc)
                put("tags", JSONArray(cleanTags.take(15)))
                put("categoryId", "22")
              },
            )
            put(
              "status",
              JSONObject().apply {
                put("privacyStatus", effectivePrivacy)
                put("selfDeclaredMadeForKids", false)
                if (cleanPublishAt != null) {
                  put("publishAt", cleanPublishAt)
                }
              },
            )
          }

        val initReq =
          Request.Builder()
            .url(YT_UPLOAD_URL)
            .header("Authorization", "Bearer $accessToken")
            .header("X-Upload-Content-Length", videoFile.length().toString())
            .header("X-Upload-Content-Type", "video/mp4")
            .post(metadata.toString().toRequestBody(jsonMedia))
            .build()

        val uploadLocation =
          http.newCall(initReq).execute().use { resp ->
            val errBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
              error("YouTube upload init failed (${resp.code}): $errBody")
            }
            resp.header("Location") ?: error("Missing YouTube resumable upload Location header.")
          }

        val uploadReq =
          Request.Builder()
            .url(uploadLocation)
            .put(videoFile.asRequestBody("video/mp4".toMediaType()))
            .build()

        val videoId =
          http.newCall(uploadReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
              error("YouTube video upload failed (${resp.code}): $raw")
            }
            JSONObject(raw).getString("id")
          }

        var thumbUploaded = false
        var thumbMsg: String? = null
        if (thumbnailFile != null && thumbnailFile.exists() && thumbnailFile.length() > 0L) {
          val thumbRes = runCatching { uploadThumbnailBytes(accessToken, videoId, thumbnailFile) }
          thumbUploaded = thumbRes.isSuccess
          thumbMsg =
            if (thumbRes.isSuccess) "Custom thumbnail uploaded"
            else thumbRes.exceptionOrNull()?.message
        }

        val url =
          if (isShort) "https://youtube.com/shorts/$videoId"
          else "https://youtube.com/watch?v=$videoId"
        YouTubeUploadResult(
          videoId = videoId,
          shortsUrl = url,
          thumbnailUploaded = thumbUploaded,
          thumbnailMessage = thumbMsg,
        )
      }
    }

  private fun uploadThumbnailBytes(
    accessToken: String,
    videoId: String,
    thumbnailFile: File,
  ) {
    val maxBytes = 1_900_000L
    val (payloadBytes, mime) =
      if (thumbnailFile.length() <= maxBytes) {
        val detectedMime =
          if (thumbnailFile.name.endsWith(".png", ignoreCase = true)) "image/png" else "image/jpeg"
        thumbnailFile.readBytes() to detectedMime
      } else {
        val bmp = BitmapFactory.decodeFile(thumbnailFile.absolutePath)
          ?: error("Unable to decode thumbnail for compression.")
        try {
          var quality = 88
          var bytes: ByteArray
          do {
            val baos = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, quality, baos)
            bytes = baos.toByteArray()
            quality -= 10
          } while (bytes.size > maxBytes && quality >= 50)
          bytes to "image/jpeg"
        } finally {
          bmp.recycle()
        }
      }

    val thumbUrl = "$YT_THUMBNAIL_UPLOAD_BASE?videoId=${urlEnc(videoId)}&uploadType=media"
    val req =
      Request.Builder()
        .url(thumbUrl)
        .header("Authorization", "Bearer $accessToken")
        .post(payloadBytes.toRequestBody(mime.toMediaType()))
        .build()
    http.newCall(req).execute().use { resp ->
      val bodyStr = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) {
        error("Thumbnail upload skipped (${resp.code}): ${bodyStr.take(180)}")
      }
    }
  }

  suspend fun fetchChannelOutliers(
    channelQuery: String,
    maxVideos: Int = 20,
  ): Result<OutlierReport> =
    withContext(Dispatchers.IO) {
      runCatching {
        val rawInput = channelQuery.trim()
        require(rawInput.isNotEmpty()) { "Enter a YouTube @handle, channel URL, or channel ID." }

        val channelId = resolveChannelId(rawInput)
        val chJson =
          youtubeGet("$YT_API_BASE/channels?part=snippet,contentDetails&id=${urlEnc(channelId)}")
        val chItem =
          chJson.optJSONArray("items")?.optJSONObject(0)
            ?: error("Channel not found on YouTube.")
        val channelTitle = chItem.optJSONObject("snippet")?.optString("title").orEmpty().ifBlank { channelId }
        val uploadsId =
          chItem.optJSONObject("contentDetails")
            ?.optJSONObject("relatedPlaylists")
            ?.optString("uploads")
            ?.takeIf { it.isNotBlank() }
            ?: error("Channel has no public uploads playlist.")

        val plJson =
          youtubeGet(
            "$YT_API_BASE/playlistItems?part=contentDetails&playlistId=${urlEnc(uploadsId)}&maxResults=${maxVideos.coerceIn(5, 30)}"
          )
        val plItems = plJson.optJSONArray("items") ?: JSONArray()
        val videoIds = mutableListOf<String>()
        for (i in 0 until plItems.length()) {
          val vid = plItems.optJSONObject(i)?.optJSONObject("contentDetails")?.optString("videoId")
          if (!vid.isNullOrBlank()) videoIds.add(vid)
        }
        require(videoIds.isNotEmpty()) { "No public videos found on $channelTitle." }

        val vidJson =
          youtubeGet(
            "$YT_API_BASE/videos?part=snippet,statistics&id=${urlEnc(videoIds.joinToString(","))}"
          )
        val vidItems = vidJson.optJSONArray("items") ?: JSONArray()

        data class RawVid(
          val id: String,
          val title: String,
          val views: Long,
          val likes: Long,
          val publishedAt: String,
        )

        val parsed = mutableListOf<RawVid>()
        for (i in 0 until vidItems.length()) {
          val v = vidItems.optJSONObject(i) ?: continue
          val snippet = v.optJSONObject("snippet") ?: continue
          val stats = v.optJSONObject("statistics") ?: JSONObject()
          parsed.add(
            RawVid(
              id = v.getString("id"),
              title = snippet.optString("title"),
              views = stats.optString("viewCount", "0").toLongOrNull() ?: 0L,
              likes = stats.optString("likeCount", "0").toLongOrNull() ?: 0L,
              publishedAt = snippet.optString("publishedAt").take(10),
            )
          )
        }

        val median = computeMedian(parsed.map { it.views })
        val divisor = maxOf(1L, median).toDouble()
        val items =
          parsed.map { rv ->
            val mult = rv.views.toDouble() / divisor
            OutlierVideoItem(
              videoId = rv.id,
              title = rv.title,
              channelTitle = channelTitle,
              views = rv.views,
              likes = rv.likes,
              medianViews = median,
              multiplier = mult,
              publishedAt = rv.publishedAt,
              url = "https://youtube.com/watch?v=${rv.id}",
              isOutlier = median > 0L && rv.views >= (median * 2.5),
            )
          }.sortedByDescending { it.multiplier }

        OutlierReport(
          channelTitle = channelTitle,
          medianViews = median,
          totalScanned = items.size,
          items = items,
        )
      }
    }

  suspend fun fetchChannelComments(maxResults: Int = 20): Result<List<CommentItem>> =
    withContext(Dispatchers.IO) {
      runCatching {
        val token = ensureValidAccessToken()
        val myJson = youtubeGetWithToken("$YT_API_BASE/channels?part=snippet&mine=true", token)
        val channelId =
          myJson.optJSONArray("items")?.optJSONObject(0)?.optString("id")
            ?.takeIf { it.isNotBlank() }
            ?: error("Could not resolve your YouTube channel ID.")

        val threadsJson =
          youtubeGetWithToken(
            "$YT_API_BASE/commentThreads?part=snippet&allThreadsRelatedToChannelId=${urlEnc(channelId)}&maxResults=${maxResults.coerceIn(5, 40)}&order=time",
            token,
          )
        val arr = threadsJson.optJSONArray("items") ?: JSONArray()
        val videoIds = mutableSetOf<String>()
        val rawComments = mutableListOf<CommentItem>()
        for (i in 0 until arr.length()) {
          val thread = arr.optJSONObject(i) ?: continue
          val threadSnippet = thread.optJSONObject("snippet") ?: continue
          val top = threadSnippet.optJSONObject("topLevelComment") ?: continue
          val topSnippet = top.optJSONObject("snippet") ?: continue
          val vid = topSnippet.optString("videoId")
          if (vid.isNotBlank()) videoIds.add(vid)
          rawComments.add(
            CommentItem(
              commentId = top.getString("id"),
              videoId = vid,
              videoTitle = vid,
              author = topSnippet.optString("authorDisplayName").ifBlank { "Viewer" },
              text = topSnippet.optString("textOriginal").ifBlank { topSnippet.optString("textDisplay") },
              publishedAt = topSnippet.optString("publishedAt").take(10),
            )
          )
        }

        if (videoIds.isNotEmpty()) {
          val titlesById = mutableMapOf<String, String>()
          val vJson =
            youtubeGetWithToken(
              "$YT_API_BASE/videos?part=snippet&id=${urlEnc(videoIds.take(40).joinToString(","))}",
              token,
            )
          val vArr = vJson.optJSONArray("items") ?: JSONArray()
          for (i in 0 until vArr.length()) {
            val vo = vArr.optJSONObject(i) ?: continue
            val t = vo.optJSONObject("snippet")?.optString("title")
            if (!t.isNullOrBlank()) titlesById[vo.getString("id")] = t
          }
          return@runCatching rawComments.map { c ->
            c.copy(videoTitle = titlesById[c.videoId] ?: c.videoTitle)
          }
        }
        rawComments
      }
    }

  suspend fun postCommentReply(parentCommentId: String, replyText: String): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        val cleanText = replyText.trim()
        require(cleanText.isNotEmpty()) { "Reply cannot be empty." }
        val token = ensureValidAccessToken()
        val body =
          JSONObject().put(
            "snippet",
            JSONObject()
              .put("parentId", parentCommentId)
              .put("textOriginal", cleanText),
          )
        val req =
          Request.Builder()
            .url("$YT_API_BASE/comments?part=snippet")
            .header("Authorization", "Bearer $token")
            .post(body.toString().toRequestBody(jsonMedia))
            .build()
        http.newCall(req).execute().use { resp ->
          val raw = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            error("Comment reply failed (${resp.code}). If permission error, reconnect YouTube in Settings. $raw")
          }
          JSONObject(raw).getString("id")
        }
      }
    }

  suspend fun fetchChannelAnalyticsSummary(localVideos: List<VideoItem>): Result<ChannelAnalyticsSummary> =
    withContext(Dispatchers.IO) {
      runCatching {
        val token = ensureValidAccessToken()
        val chJson =
          youtubeGetWithToken("$YT_API_BASE/channels?part=snippet,statistics&mine=true", token)
        val ch =
          chJson.optJSONArray("items")?.optJSONObject(0)
            ?: error("Could not load your YouTube channel.")
        val snippet = ch.optJSONObject("snippet") ?: JSONObject()
        val stats = ch.optJSONObject("statistics") ?: JSONObject()

        val uploaded = localVideos.filter { !it.youtube_video_id.isNullOrBlank() }.take(40)
        val synced = mutableListOf<SyncedVideoStats>()
        if (uploaded.isNotEmpty()) {
          val localByYtId = uploaded.associateBy { it.youtube_video_id!! }
          val vJson =
            youtubeGetWithToken(
              "$YT_API_BASE/videos?part=snippet,statistics&id=${urlEnc(localByYtId.keys.joinToString(","))}",
              token,
            )
          val vArr = vJson.optJSONArray("items") ?: JSONArray()
          for (i in 0 until vArr.length()) {
            val vo = vArr.optJSONObject(i) ?: continue
            val ytId = vo.getString("id")
            val localItem = localByYtId[ytId]
            val vs = vo.optJSONObject("statistics") ?: JSONObject()
            val vt = vo.optJSONObject("snippet")?.optString("title").orEmpty().ifBlank { localItem?.title ?: ytId }
            synced.add(
              SyncedVideoStats(
                localId = localItem?.id ?: ytId,
                youtubeVideoId = ytId,
                title = vt,
                views = vs.optString("viewCount", "0").toLongOrNull() ?: 0L,
                likes = vs.optString("likeCount", "0").toLongOrNull() ?: 0L,
                comments = vs.optString("commentCount", "0").toLongOrNull() ?: 0L,
              )
            )
          }
        }

        ChannelAnalyticsSummary(
          channelTitle = snippet.optString("title").ifBlank { "My Channel" },
          subscribers = stats.optString("subscriberCount", "0").toLongOrNull() ?: 0L,
          totalViews = stats.optString("viewCount", "0").toLongOrNull() ?: 0L,
          totalVideos = stats.optString("videoCount", "0").toLongOrNull() ?: 0L,
          syncedVideos = synced.sortedByDescending { it.views },
        )
      }
    }

  private fun resolveChannelId(rawInput: String): String {
    val clean = rawInput.trim()
    val channelUrlMatch = Regex("""youtube\.com/channel/(UC[A-Za-z0-9_-]+)""", RegexOption.IGNORE_CASE).find(clean)
    if (channelUrlMatch != null) return channelUrlMatch.groupValues[1]
    if (clean.startsWith("UC") && clean.length >= 20 && !clean.contains(" ")) return clean

    val handleMatch = Regex("""(?:youtube\.com/)?(@[A-Za-z0-9._-]+)""").find(clean)
    if (handleMatch != null) {
      val handle = handleMatch.groupValues[1]
      val json = youtubeGet("$YT_API_BASE/channels?part=id&forHandle=${urlEnc(handle)}")
      val found = json.optJSONArray("items")?.optJSONObject(0)?.optString("id")
      if (!found.isNullOrBlank()) return found
    }

    val searchJson =
      youtubeGet("$YT_API_BASE/search?part=snippet&type=channel&maxResults=1&q=${urlEnc(clean)}")
    val found =
      searchJson.optJSONArray("items")
        ?.optJSONObject(0)
        ?.optJSONObject("snippet")
        ?.optString("channelId")
    return found?.takeIf { it.isNotBlank() }
      ?: error("Could not find YouTube channel for \"$rawInput\". Try @handle or UC... channel ID.")
  }

  private fun youtubeGet(url: String): JSONObject {
    val hasOAuth =
      preferences.getYouTubeAccessToken().isNotEmpty() ||
        preferences.getYouTubeRefreshToken().isNotEmpty()
    if (hasOAuth) {
      return youtubeGetWithToken(url, ensureValidAccessToken())
    }
    val pubKey = preferences.getYouTubePublicApiKey()
    if (pubKey.isNotBlank()) {
      val sep = if (url.contains("?")) "&" else "?"
      val req = Request.Builder().url("$url${sep}key=${urlEnc(pubKey)}").get().build()
      http.newCall(req).execute().use { resp ->
        val raw = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) error("YouTube API error (${resp.code}): ${raw.take(200)}")
        return JSONObject(raw)
      }
    }
    error("Connect YouTube in Settings (or add a YouTube Data API Key) to use Outlier Radar.")
  }

  private fun youtubeGetWithToken(url: String, token: String): JSONObject {
    val req = Request.Builder().url(url).header("Authorization", "Bearer $token").get().build()
    http.newCall(req).execute().use { resp ->
      val raw = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) {
        error("YouTube API error (${resp.code}): ${raw.take(220)}")
      }
      return JSONObject(raw)
    }
  }

  private fun exchangeCodeForTokens(
    cfg: YouTubeClientConfig,
    code: String,
    redirectUri: String,
    codeVerifier: String,
  ) {
    val form =
      FormBody.Builder()
        .add("code", code)
        .add("client_id", cfg.clientId)
        .add("redirect_uri", redirectUri)
        .add("grant_type", "authorization_code")
        .add("code_verifier", codeVerifier)
        .apply { if (!cfg.clientSecret.isNullOrEmpty()) add("client_secret", cfg.clientSecret) }
        .build()

    val req = Request.Builder().url(OAUTH_TOKEN_URL).post(form).build()
    http.newCall(req).execute().use { resp ->
      val raw = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) error("Token exchange failed (${resp.code}): $raw")
      val json = JSONObject(raw)
      val expiresSec = json.optLong("expires_in", 3600L)
      preferences.saveYouTubeTokens(
        accessToken = json.getString("access_token"),
        refreshToken = json.optString("refresh_token").takeIf { it.isNotBlank() },
        expiresAtMs = System.currentTimeMillis() + (expiresSec - 60L) * 1000L,
      )
    }
  }

  private fun ensureValidAccessToken(): String {
    val access = preferences.getYouTubeAccessToken()
    val expiry = preferences.getYouTubeTokenExpiryMs()
    if (access.isNotEmpty() && System.currentTimeMillis() < expiry) {
      return access
    }

    val refresh = preferences.getYouTubeRefreshToken()
    if (refresh.isEmpty()) {
      error("YouTube account is not connected. Tap Connect YouTube in Settings.")
    }
    val cfg = parseClientSecrets(preferences.getYouTubeClientSecretsJson())
    val form =
      FormBody.Builder()
        .add("refresh_token", refresh)
        .add("client_id", cfg.clientId)
        .add("grant_type", "refresh_token")
        .apply { if (!cfg.clientSecret.isNullOrEmpty()) add("client_secret", cfg.clientSecret) }
        .build()

    val req = Request.Builder().url(OAUTH_TOKEN_URL).post(form).build()
    http.newCall(req).execute().use { resp ->
      val raw = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) error("Token refresh failed (${resp.code}): $raw")
      val json = JSONObject(raw)
      val newAccess = json.getString("access_token")
      val expiresSec = json.optLong("expires_in", 3600L)
      preferences.saveYouTubeTokens(
        accessToken = newAccess,
        refreshToken = null,
        expiresAtMs = System.currentTimeMillis() + (expiresSec - 60L) * 1000L,
      )
      return newAccess
    }
  }

  private fun fetchChannelTitle(): String? {
    return try {
      val token = ensureValidAccessToken()
      val req =
        Request.Builder()
          .url(YT_CHANNELS_URL)
          .header("Authorization", "Bearer $token")
          .get()
          .build()
      http.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) return null
        val items = JSONObject(resp.body?.string().orEmpty()).optJSONArray("items") ?: return null
        items.optJSONObject(0)?.optJSONObject("snippet")?.optString("title")
      }
    } catch (_: Exception) {
      null
    }
  }

  private fun writeHtmlResponse(socket: java.net.Socket, bodyHtml: String) {
    val html =
      "<html><body style='font-family:sans-serif;padding:32px;'>$bodyHtml</body></html>"
    val response =
      "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${html.toByteArray().size}\r\nConnection: close\r\n\r\n$html"
    socket.getOutputStream().write(response.toByteArray(StandardCharsets.UTF_8))
    socket.getOutputStream().flush()
  }

  private fun randomUrlSafe(byteCount: Int): String {
    val bytes = ByteArray(byteCount)
    SecureRandom().nextBytes(bytes)
    return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
  }

  private fun sha256Base64Url(value: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(StandardCharsets.US_ASCII))
    return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
  }

  private fun urlEnc(value: String): String =
    URLEncoder.encode(value, StandardCharsets.UTF_8.name())

  private fun parseQuery(query: String): Map<String, String> =
    query
      .split("&")
      .mapNotNull { pair ->
        val idx = pair.indexOf('=')
        if (idx <= 0) null
        else {
          val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8")
          val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
          k to v
        }
      }
      .toMap()
}
