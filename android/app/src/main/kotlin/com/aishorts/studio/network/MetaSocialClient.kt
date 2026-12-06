package com.aishorts.studio.network

import com.aishorts.studio.data.AppPreferences
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.concurrent.TimeUnit

data class MetaUploadResult(
  val platform: String,
  val mediaId: String,
  val postUrl: String,
)

data class DiscoveredMetaAccount(
  val pageId: String,
  val pageName: String,
  val pageAccessToken: String,
  val igUserId: String?,
  val igUsername: String?,
)

/**
 * Direct standalone Meta Graph API v22.0 publisher for Facebook Pages and Instagram Reels.
 * Uses binary upload directly from device storage without a backend server.
 */
class MetaSocialClient(private val preferences: AppPreferences) {

  private val http =
    OkHttpClient.Builder()
      .connectTimeout(30, TimeUnit.SECONDS)
      .readTimeout(600, TimeUnit.SECONDS)
      .writeTimeout(600, TimeUnit.SECONDS)
      .build()

  companion object {
    private const val GRAPH_BASE = "https://graph.facebook.com/v22.0"
    private const val IG_RUPLOAD_BASE = "https://rupload.facebook.com/ig-api-upload/v22.0"

    fun buildSocialCaption(
      title: String,
      description: String,
      hashtags: List<String>,
      maxChars: Int = 2200,
    ): String {
      val cleanTags =
        hashtags
          .map { it.trim().removePrefix("#").replace(Regex("\\s+"), "") }
          .filter { it.isNotEmpty() }
          .distinctBy { it.lowercase() }
          .take(10)
          .joinToString(" ") { "#$it" }
      return listOf(title.trim(), description.trim(), cleanTags)
        .filter { it.isNotBlank() }
        .joinToString("\n\n")
        .take(maxChars)
    }

    /**
     * Converts a UTC ISO-8601 schedule timestamp into Meta's Unix timestamp (seconds),
     * enforcing Meta's 10-minute minimum future lead time requirement.
     */
    fun computeFacebookScheduledUnixSeconds(
      publishAtIso: String?,
      nowInstant: Instant = Instant.now(),
    ): Long? {
      val clean = publishAtIso?.trim()?.takeIf { it.isNotEmpty() } ?: return null
      val target = Instant.parse(clean)
      val minAllowed = nowInstant.plusSeconds(600L)
      return maxOf(target.epochSecond, minAllowed.epochSecond)
    }

    /**
     * Parses Meta Graph API `/me/accounts?fields=id,name,access_token,instagram_business_account{id,username}`
     * payload (or a single `/me` Page fallback object) using Gson so unit tests run cleanly on JVM.
     */
    fun parseDiscoveredPagesJson(
      rawJson: String,
      fallbackAccessToken: String = "",
    ): List<DiscoveredMetaAccount> {
      val trimmed = rawJson.trim()
      if (trimmed.isEmpty()) return emptyList()
      val root = JsonParser.parseString(trimmed).asJsonObject
      val results = mutableListOf<DiscoveredMetaAccount>()

      fun parseEntry(obj: com.google.gson.JsonObject) {
        val id = obj.get("id")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
        if (id.isEmpty()) return
        val name = obj.get("name")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty().ifBlank { id }
        val pageToken =
          obj.get("access_token")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
            .ifBlank { fallbackAccessToken.trim() }
        val igObj =
          obj.get("instagram_business_account")?.takeIf { it.isJsonObject }?.asJsonObject
        val igId = igObj?.get("id")?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf { it.isNotEmpty() }
        val igUser = igObj?.get("username")?.takeIf { !it.isJsonNull }?.asString?.trim()?.takeIf { it.isNotEmpty() }
        results.add(
          DiscoveredMetaAccount(
            pageId = id,
            pageName = name,
            pageAccessToken = pageToken,
            igUserId = igId,
            igUsername = igUser,
          )
        )
      }

      val dataArr = root.get("data")?.takeIf { it.isJsonArray }?.asJsonArray
      if (dataArr != null) {
        dataArr.forEach { el ->
          if (el.isJsonObject) parseEntry(el.asJsonObject)
        }
      } else if (root.has("id")) {
        parseEntry(root)
      }
      return results
    }
  }

  fun hasFacebookConfig(): Boolean =
    preferences.getFacebookPageId().isNotBlank() && preferences.getFacebookPageAccessToken().isNotBlank()

  fun hasInstagramConfig(): Boolean =
    preferences.getInstagramUserId().isNotBlank() && preferences.getEffectiveInstagramToken().isNotBlank()

  suspend fun verifyFacebookPage(
    pageId: String = preferences.getFacebookPageId(),
    token: String = preferences.getFacebookPageAccessToken(),
  ): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        val cleanPageId = pageId.trim()
        val cleanToken = token.trim()
        require(cleanPageId.isNotEmpty()) { "Facebook Page ID is empty." }
        require(cleanToken.isNotEmpty()) { "Facebook Page Access Token is empty." }
        val req =
          Request.Builder()
            .url("$GRAPH_BASE/$cleanPageId?fields=id,name&access_token=$cleanToken")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
          val raw = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) error(parseGraphError(raw, resp.code))
          val name = JSONObject(raw).optString("name").ifBlank { cleanPageId }
          "Facebook Page verified: $name"
        }
      }
    }

  suspend fun verifyInstagramAccount(
    igUserId: String = preferences.getInstagramUserId(),
    token: String = preferences.getEffectiveInstagramToken(),
  ): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        val cleanIgId = igUserId.trim()
        val cleanToken = token.trim()
        require(cleanIgId.isNotEmpty()) { "Instagram User ID is empty." }
        require(cleanToken.isNotEmpty()) { "Instagram / Page Access Token is empty." }
        val req =
          Request.Builder()
            .url("$GRAPH_BASE/$cleanIgId?fields=id,username&access_token=$cleanToken")
            .get()
            .build()
        http.newCall(req).execute().use { resp ->
          val raw = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) error(parseGraphError(raw, resp.code))
          val username = JSONObject(raw).optString("username").ifBlank { cleanIgId }
          "Instagram verified: @$username"
        }
      }
    }

  suspend fun fetchPagesAndIgAccounts(userOrPageToken: String): Result<List<DiscoveredMetaAccount>> =
    withContext(Dispatchers.IO) {
      runCatching {
        val cleanToken = userOrPageToken.trim()
        require(cleanToken.isNotEmpty()) { "Paste a Meta User Access Token (or Page Token) first." }
        val encodedToken = URLEncoder.encode(cleanToken, StandardCharsets.UTF_8.name())
        val fields = URLEncoder.encode("id,name,access_token,instagram_business_account{id,username}", StandardCharsets.UTF_8.name())
        val accountsReq =
          Request.Builder()
            .url("$GRAPH_BASE/me/accounts?fields=$fields&limit=50&access_token=$encodedToken")
            .get()
            .build()
        val accounts =
          http.newCall(accountsReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
              error(parseGraphError(raw, resp.code))
            }
            parseDiscoveredPagesJson(raw, fallbackAccessToken = cleanToken)
          }
        if (accounts.isNotEmpty()) {
          return@runCatching accounts
        }
        // If user pasted a direct Page Access Token instead of a User Token, probe /me directly
        val pageFields = URLEncoder.encode("id,name,instagram_business_account{id,username}", StandardCharsets.UTF_8.name())
        val selfReq =
          Request.Builder()
            .url("$GRAPH_BASE/me?fields=$pageFields&access_token=$encodedToken")
            .get()
            .build()
        http.newCall(selfReq).execute().use { resp ->
          val raw = resp.body?.string().orEmpty()
          if (resp.isSuccessful) {
            parseDiscoveredPagesJson(raw, fallbackAccessToken = cleanToken)
          } else {
            emptyList()
          }
        }
      }
    }

  suspend fun uploadToFacebookPage(
    videoFile: File,
    title: String,
    description: String,
    hashtags: List<String>,
    thumbnailFile: File? = null,
    publishAtIso: String? = null,
    isPrivateDraft: Boolean = false,
  ): Result<MetaUploadResult> =
    withContext(Dispatchers.IO) {
      runCatching {
        val pageId = preferences.getFacebookPageId()
        val token = preferences.getFacebookPageAccessToken()
        require(pageId.isNotBlank() && token.isNotBlank()) {
          "Configure Facebook Page ID & Page Access Token in Settings first."
        }
        require(videoFile.exists() && videoFile.length() > 0L) { "Video file not found." }

        val fullDesc = buildSocialCaption(title, description, hashtags, maxChars = 5000)
        val scheduledEpoch = computeFacebookScheduledUnixSeconds(publishAtIso)

        val bodyBuilder =
          MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("access_token", token)
            .addFormDataPart("title", title.trim().take(255))
            .addFormDataPart("description", fullDesc)
            .addFormDataPart(
              "source",
              videoFile.name.ifBlank { "video.mp4" },
              videoFile.asRequestBody("video/mp4".toMediaType()),
            )

        if (scheduledEpoch != null) {
          bodyBuilder.addFormDataPart("published", "false")
          bodyBuilder.addFormDataPart("scheduled_publish_time", scheduledEpoch.toString())
        } else if (isPrivateDraft) {
          bodyBuilder.addFormDataPart("published", "false")
        } else {
          bodyBuilder.addFormDataPart("published", "true")
        }

        if (thumbnailFile != null && thumbnailFile.exists() && thumbnailFile.length() > 0L) {
          val mime =
            if (thumbnailFile.name.endsWith(".png", ignoreCase = true)) "image/png" else "image/jpeg"
          bodyBuilder.addFormDataPart(
            "thumb",
            thumbnailFile.name,
            thumbnailFile.asRequestBody(mime.toMediaType()),
          )
        }

        val req =
          Request.Builder()
            .url("$GRAPH_BASE/$pageId/videos")
            .post(bodyBuilder.build())
            .build()

        http.newCall(req).execute().use { resp ->
          val raw = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) error("Facebook upload failed (${resp.code}): ${parseGraphError(raw, resp.code)}")
          val id = JSONObject(raw).getString("id")
          MetaUploadResult(
            platform = "Facebook",
            mediaId = id,
            postUrl = "https://www.facebook.com/$id",
          )
        }
      }
    }

  suspend fun uploadToInstagramReel(
    videoFile: File,
    title: String,
    description: String,
    hashtags: List<String>,
  ): Result<MetaUploadResult> =
    withContext(Dispatchers.IO) {
      runCatching {
        val igUserId = preferences.getInstagramUserId()
        val token = preferences.getEffectiveInstagramToken()
        require(igUserId.isNotBlank() && token.isNotBlank()) {
          "Configure Instagram User ID & Access Token in Settings first."
        }
        require(videoFile.exists() && videoFile.length() > 0L) { "Video file not found." }

        val caption = buildSocialCaption(title, description, hashtags, maxChars = 2200)

        // Step 1: Initialize resumable Reel upload container
        val initBody =
          MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("access_token", token)
            .addFormDataPart("upload_type", "resumable")
            .addFormDataPart("media_type", "REELS")
            .addFormDataPart("caption", caption)
            .addFormDataPart("share_to_feed", "true")
            .build()

        val initReq =
          Request.Builder()
            .url("$GRAPH_BASE/$igUserId/media")
            .post(initBody)
            .build()

        val (containerId, ruploadUri) =
          http.newCall(initReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("IG container init failed: ${parseGraphError(raw, resp.code)}")
            val json = JSONObject(raw)
            val id = json.getString("id")
            val uri = json.optString("uri").ifBlank { "$IG_RUPLOAD_BASE/$id" }
            id to uri
          }

        // Step 2: Binary stream upload to rupload.facebook.com
        val binReq =
          Request.Builder()
            .url(ruploadUri)
            .header("Authorization", "OAuth $token")
            .header("offset", "0")
            .header("file_size", videoFile.length().toString())
            .post(videoFile.asRequestBody("application/octet-stream".toMediaType()))
            .build()

        http.newCall(binReq).execute().use { resp ->
          val raw = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) error("IG binary upload failed: ${parseGraphError(raw, resp.code)}")
        }

        // Step 3: Poll until container status finishes processing
        var finished = false
        for (attempt in 0 until 40) {
          val pollReq =
            Request.Builder()
              .url("$GRAPH_BASE/$containerId?fields=status_code,status&access_token=$token")
              .get()
              .build()
          val statusCode =
            http.newCall(pollReq).execute().use { resp ->
              val raw = resp.body?.string().orEmpty()
              if (!resp.isSuccessful) error("IG status poll failed: ${parseGraphError(raw, resp.code)}")
              val json = JSONObject(raw)
              json.optString("status_code").uppercase()
            }
          when (statusCode) {
            "FINISHED" -> {
              finished = true
              break
            }
            "ERROR", "EXPIRED" -> error("Instagram video processing failed ($statusCode).")
            else -> delay(3000L)
          }
        }
        if (!finished) error("Timed out waiting for Instagram Reel processing.")

        // Step 4: Publish container to Instagram Reels feed
        val publishBody =
          MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("creation_id", containerId)
            .addFormDataPart("access_token", token)
            .build()
        val publishReq =
          Request.Builder()
            .url("$GRAPH_BASE/$igUserId/media_publish")
            .post(publishBody)
            .build()

        val mediaId =
          http.newCall(publishReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("IG publish failed: ${parseGraphError(raw, resp.code)}")
            JSONObject(raw).getString("id")
          }

        val permalink =
          runCatching {
            val linkReq =
              Request.Builder()
                .url("$GRAPH_BASE/$mediaId?fields=permalink&access_token=$token")
                .get()
                .build()
            http.newCall(linkReq).execute().use { resp ->
              if (!resp.isSuccessful) null
              else JSONObject(resp.body?.string().orEmpty()).optString("permalink").takeIf { it.isNotBlank() }
            }
          }.getOrNull() ?: "https://www.instagram.com/reel/"

        MetaUploadResult(
          platform = "Instagram",
          mediaId = mediaId,
          postUrl = permalink,
        )
      }
    }

  private fun parseGraphError(raw: String, code: Int): String {
    if (raw.isBlank()) return "HTTP $code"
    return try {
      JSONObject(raw).optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() } ?: raw
    } catch (_: Exception) {
      raw
    }
  }
}
