package com.aishorts.studio.data

import android.content.Context
import android.content.SharedPreferences
import com.aishorts.studio.network.AiTextProvider
import com.aishorts.studio.network.QueuedTopic
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class AppPreferences(context: Context) {

  private val prefs: SharedPreferences =
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
  private val gson = Gson()

  fun getGeminiApiKey(): String = prefs.getString(KEY_GEMINI_API_KEY, "")?.trim() ?: ""

  fun setGeminiApiKey(key: String) {
    prefs.edit().putString(KEY_GEMINI_API_KEY, key.trim()).apply()
  }

  fun getTextProvider(): AiTextProvider =
    AiTextProvider.fromId(prefs.getString(KEY_TEXT_PROVIDER, AiTextProvider.GEMINI.id))

  fun setTextProvider(provider: AiTextProvider) {
    prefs.edit().putString(KEY_TEXT_PROVIDER, provider.id).apply()
  }

  fun getProviderApiKey(provider: AiTextProvider): String =
    when (provider) {
      AiTextProvider.GEMINI -> getGeminiApiKey()
      AiTextProvider.OPENAI -> prefs.getString(KEY_OPENAI_API_KEY, "")?.trim() ?: ""
      AiTextProvider.OPENROUTER -> prefs.getString(KEY_OPENROUTER_API_KEY, "")?.trim() ?: ""
      AiTextProvider.DEEPSEEK -> prefs.getString(KEY_DEEPSEEK_API_KEY, "")?.trim() ?: ""
    }

  fun setProviderApiKey(provider: AiTextProvider, key: String) {
    val clean = key.trim()
    when (provider) {
      AiTextProvider.GEMINI -> setGeminiApiKey(clean)
      AiTextProvider.OPENAI -> prefs.edit().putString(KEY_OPENAI_API_KEY, clean).apply()
      AiTextProvider.OPENROUTER -> prefs.edit().putString(KEY_OPENROUTER_API_KEY, clean).apply()
      AiTextProvider.DEEPSEEK -> prefs.edit().putString(KEY_DEEPSEEK_API_KEY, clean).apply()
    }
  }

  fun getCustomTextModel(): String = prefs.getString(KEY_CUSTOM_TEXT_MODEL, "")?.trim() ?: ""

  fun setCustomTextModel(model: String) {
    prefs.edit().putString(KEY_CUSTOM_TEXT_MODEL, model.trim()).apply()
  }

  fun getYouTubePublicApiKey(): String = prefs.getString(KEY_YT_PUBLIC_API_KEY, "")?.trim() ?: ""

  fun setYouTubePublicApiKey(key: String) {
    prefs.edit().putString(KEY_YT_PUBLIC_API_KEY, key.trim()).apply()
  }

  fun getYouTubeClientSecretsJson(): String =
    prefs.getString(KEY_YT_CLIENT_SECRETS, "")?.trim() ?: ""

  fun setYouTubeClientSecretsJson(json: String) {
    prefs.edit().putString(KEY_YT_CLIENT_SECRETS, json.trim()).apply()
  }

  fun getYouTubeAccessToken(): String = prefs.getString(KEY_YT_ACCESS_TOKEN, "") ?: ""

  fun getYouTubeRefreshToken(): String = prefs.getString(KEY_YT_REFRESH_TOKEN, "") ?: ""

  fun getYouTubeTokenExpiryMs(): Long = prefs.getLong(KEY_YT_TOKEN_EXPIRY_MS, 0L)

  fun getYouTubeChannelTitle(): String = prefs.getString(KEY_YT_CHANNEL_TITLE, "") ?: ""

  fun saveYouTubeTokens(
    accessToken: String,
    refreshToken: String?,
    expiresAtMs: Long,
    channelTitle: String? = null,
  ) {
    val editor =
      prefs
        .edit()
        .putString(KEY_YT_ACCESS_TOKEN, accessToken)
        .putLong(KEY_YT_TOKEN_EXPIRY_MS, expiresAtMs)
    if (!refreshToken.isNullOrBlank()) {
      editor.putString(KEY_YT_REFRESH_TOKEN, refreshToken)
    }
    if (channelTitle != null) {
      editor.putString(KEY_YT_CHANNEL_TITLE, channelTitle)
    }
    editor.apply()
  }

  fun clearYouTubeAuth() {
    prefs
      .edit()
      .remove(KEY_YT_ACCESS_TOKEN)
      .remove(KEY_YT_REFRESH_TOKEN)
      .remove(KEY_YT_TOKEN_EXPIRY_MS)
      .remove(KEY_YT_CHANNEL_TITLE)
      .apply()
  }

  fun getGitHubRepo(): String =
    prefs.getString(KEY_GITHUB_REPO, DEFAULT_GITHUB_REPO)?.trim() ?: DEFAULT_GITHUB_REPO

  fun setGitHubRepo(repo: String) {
    prefs.edit().putString(KEY_GITHUB_REPO, repo.trim()).apply()
  }

  fun isAutoCheckUpdates(): Boolean = prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true)

  fun setAutoCheckUpdates(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_AUTO_CHECK_UPDATES, enabled).apply()
  }

  fun isAutoDownloadUpdates(): Boolean = prefs.getBoolean(KEY_AUTO_DOWNLOAD_UPDATES, true)

  fun setAutoDownloadUpdates(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_AUTO_DOWNLOAD_UPDATES, enabled).apply()
  }

  fun getChannelNiche(): String = prefs.getString(KEY_CHANNEL_NICHE, "")?.trim() ?: ""

  fun setChannelNiche(value: String) {
    prefs.edit().putString(KEY_CHANNEL_NICHE, value.trim()).apply()
  }

  fun getTargetAudience(): String = prefs.getString(KEY_TARGET_AUDIENCE, "")?.trim() ?: ""

  fun setTargetAudience(value: String) {
    prefs.edit().putString(KEY_TARGET_AUDIENCE, value.trim()).apply()
  }

  fun getBlockedTopics(): String = prefs.getString(KEY_BLOCKED_TOPICS, "")?.trim() ?: ""

  fun setBlockedTopics(value: String) {
    prefs.edit().putString(KEY_BLOCKED_TOPICS, value.trim()).apply()
  }

  fun getApprovedLessons(): List<String> {
    val raw = prefs.getString(KEY_APPROVED_LESSONS, "[]") ?: "[]"
    return try {
      val type = object : TypeToken<List<String>>() {}.type
      gson.fromJson<List<String>>(raw, type) ?: emptyList()
    } catch (_: Exception) {
      emptyList()
    }
  }

  fun addApprovedLesson(lesson: String) {
    val clean = lesson.trim()
    if (clean.isEmpty()) return
    val current = getApprovedLessons().toMutableList()
    if (current.none { it.equals(clean, ignoreCase = true) }) {
      current.add(0, clean)
      prefs.edit().putString(KEY_APPROVED_LESSONS, gson.toJson(current.take(8))).apply()
    }
  }

  fun removeApprovedLesson(lesson: String) {
    val remaining = getApprovedLessons().filterNot { it == lesson }
    prefs.edit().putString(KEY_APPROVED_LESSONS, gson.toJson(remaining)).apply()
  }

  fun getBrandLabel(): String = prefs.getString(KEY_BRAND_LABEL, "LOST RELICS")?.trim() ?: "LOST RELICS"

  fun setBrandLabel(label: String) {
    prefs.edit().putString(KEY_BRAND_LABEL, label.trim()).apply()
  }

  fun isAutoRotateTheme(): Boolean = prefs.getBoolean(KEY_AUTO_ROTATE_THEME, true)

  fun setAutoRotateTheme(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_AUTO_ROTATE_THEME, enabled).apply()
  }

  fun getAndAdvanceThemeIndex(themeCount: Int): Int {
    if (themeCount <= 0) return 0
    val current = prefs.getInt(KEY_THEME_ROT_INDEX, 0).coerceAtLeast(0)
    prefs.edit().putInt(KEY_THEME_ROT_INDEX, (current + 1) % themeCount).apply()
    return current % themeCount
  }

  fun peekThemeIndex(themeCount: Int): Int =
    if (themeCount <= 0) 0 else prefs.getInt(KEY_THEME_ROT_INDEX, 0).coerceAtLeast(0) % themeCount

  // Sticky Studio Preferences
  fun getStudioAspectRatio(): String = prefs.getString(KEY_STUDIO_ASPECT_RATIO, "9:16") ?: "9:16"

  fun setStudioAspectRatio(ratio: String) {
    prefs.edit().putString(KEY_STUDIO_ASPECT_RATIO, ratio).apply()
  }

  fun getStudioDurationSec(): Int = prefs.getInt(KEY_STUDIO_DURATION_SEC, 15).coerceIn(15, 600)

  fun setStudioDurationSec(seconds: Int) {
    prefs.edit().putInt(KEY_STUDIO_DURATION_SEC, seconds.coerceIn(15, 600)).apply()
  }

  fun getStudioResolution(): String = prefs.getString(KEY_STUDIO_RESOLUTION, "1080p") ?: "1080p"

  fun setStudioResolution(resolution: String) {
    prefs.edit().putString(KEY_STUDIO_RESOLUTION, resolution).apply()
  }

  fun getStudioVoiceId(): String = prefs.getString(KEY_STUDIO_VOICE_ID, "auto") ?: "auto"

  fun setStudioVoiceId(voiceId: String) {
    prefs.edit().putString(KEY_STUDIO_VOICE_ID, voiceId).apply()
  }

  fun getStudioLanguage(): String = prefs.getString(KEY_STUDIO_LANGUAGE, "en") ?: "en"

  fun setStudioLanguage(lang: String) {
    prefs.edit().putString(KEY_STUDIO_LANGUAGE, lang).apply()
  }

  fun getStudioStyle(): String = prefs.getString(KEY_STUDIO_STYLE, "cinematic") ?: "cinematic"

  fun setStudioStyle(style: String) {
    prefs.edit().putString(KEY_STUDIO_STYLE, style).apply()
  }

  fun getStudioRecipeId(): String =
    prefs.getString(KEY_STUDIO_RECIPE_ID, "lost-relics-mystery") ?: "lost-relics-mystery"

  fun setStudioRecipeId(recipeId: String) {
    prefs.edit().putString(KEY_STUDIO_RECIPE_ID, recipeId).apply()
  }

  fun isLockedTtsVoiceEnabled(): Boolean = prefs.getBoolean(KEY_LOCKED_TTS_VOICE, true)

  fun setLockedTtsVoiceEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_LOCKED_TTS_VOICE, enabled).apply()
  }

  fun isAutoUploadEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_UPLOAD_ENABLED, false)

  fun setAutoUploadEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_AUTO_UPLOAD_ENABLED, enabled).apply()
  }

  fun getAutoUploadPrivacy(): String =
    prefs.getString(KEY_AUTO_UPLOAD_PRIVACY, "private") ?: "private"

  fun setAutoUploadPrivacy(privacy: String) {
    prefs.edit().putString(KEY_AUTO_UPLOAD_PRIVACY, privacy).apply()
  }

  // Topic Queue & Daily Autopilot
  fun getTopicQueue(): List<QueuedTopic> {
    val raw = prefs.getString(KEY_TOPIC_QUEUE_JSON, null) ?: return emptyList()
    return runCatching {
      gson.fromJson(raw, Array<QueuedTopic>::class.java)?.toList().orEmpty()
    }.getOrDefault(emptyList())
  }

  fun saveTopicQueue(items: List<QueuedTopic>) {
    prefs.edit().putString(KEY_TOPIC_QUEUE_JSON, gson.toJson(items.take(30))).apply()
  }

  fun enqueueTopic(item: QueuedTopic): List<QueuedTopic> {
    val clean = item.topic.trim()
    if (clean.isEmpty()) return getTopicQueue()
    val current = getTopicQueue().toMutableList()
    if (current.none { it.topic.equals(clean, ignoreCase = true) }) {
      current.add(item.copy(topic = clean))
      saveTopicQueue(current)
    }
    return getTopicQueue()
  }

  fun removeQueuedTopic(id: String): List<QueuedTopic> {
    val updated = getTopicQueue().filterNot { it.id == id }
    saveTopicQueue(updated)
    return updated
  }

  fun clearTopicQueue() {
    prefs.edit().remove(KEY_TOPIC_QUEUE_JSON).apply()
  }

  fun isDailyAutopilotEnabled(): Boolean = prefs.getBoolean(KEY_DAILY_AUTOPILOT_ENABLED, false)

  fun setDailyAutopilotEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_DAILY_AUTOPILOT_ENABLED, enabled).apply()
  }

  fun getLastAutopilotRunDate(): String = prefs.getString(KEY_AUTOPILOT_LAST_DATE, "") ?: ""

  fun setLastAutopilotRunDate(dateStr: String) {
    prefs.edit().putString(KEY_AUTOPILOT_LAST_DATE, dateStr).apply()
  }

  fun getAndAdvanceAutopilotChipCursor(size: Int): Int {
    if (size <= 0) return 0
    val cur = prefs.getInt(KEY_AUTOPILOT_CHIP_CURSOR, 0).coerceAtLeast(0) % size
    prefs.edit().putInt(KEY_AUTOPILOT_CHIP_CURSOR, (cur + 1) % size).apply()
    return cur
  }

  // Meta (Facebook Page + Instagram Professional) Auto-Upload Config
  fun getFacebookPageId(): String = prefs.getString(KEY_FB_PAGE_ID, "")?.trim() ?: ""

  fun setFacebookPageId(pageId: String) {
    prefs.edit().putString(KEY_FB_PAGE_ID, pageId.trim()).apply()
  }

  fun getFacebookPageAccessToken(): String = prefs.getString(KEY_FB_PAGE_TOKEN, "")?.trim() ?: ""

  fun setFacebookPageAccessToken(token: String) {
    prefs.edit().putString(KEY_FB_PAGE_TOKEN, token.trim()).apply()
  }

  fun isAutoUploadFacebook(): Boolean = prefs.getBoolean(KEY_AUTO_UPLOAD_FB, false)

  fun setAutoUploadFacebook(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_AUTO_UPLOAD_FB, enabled).apply()
  }

  fun getInstagramUserId(): String = prefs.getString(KEY_IG_USER_ID, "")?.trim() ?: ""

  fun setInstagramUserId(userId: String) {
    prefs.edit().putString(KEY_IG_USER_ID, userId.trim()).apply()
  }

  fun getInstagramAccessToken(): String = prefs.getString(KEY_IG_ACCESS_TOKEN, "")?.trim() ?: ""

  fun setInstagramAccessToken(token: String) {
    prefs.edit().putString(KEY_IG_ACCESS_TOKEN, token.trim()).apply()
  }

  fun getEffectiveInstagramToken(): String =
    getInstagramAccessToken().ifBlank { getFacebookPageAccessToken() }

  fun isAutoUploadInstagram(): Boolean = prefs.getBoolean(KEY_AUTO_UPLOAD_IG, false)

  fun setAutoUploadInstagram(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_AUTO_UPLOAD_IG, enabled).apply()
  }

  companion object {
    private const val PREFS_NAME = "ai_shorts_standalone_prefs"
    private const val KEY_GEMINI_API_KEY = "gemini_api_key"
    private const val KEY_TEXT_PROVIDER = "ai_text_provider"
    private const val KEY_OPENAI_API_KEY = "openai_api_key"
    private const val KEY_OPENROUTER_API_KEY = "openrouter_api_key"
    private const val KEY_DEEPSEEK_API_KEY = "deepseek_api_key"
    private const val KEY_CUSTOM_TEXT_MODEL = "custom_text_model"
    private const val KEY_YT_PUBLIC_API_KEY = "yt_public_api_key"
    private const val KEY_YT_CLIENT_SECRETS = "yt_client_secrets"
    private const val KEY_YT_ACCESS_TOKEN = "yt_access_token"
    private const val KEY_YT_REFRESH_TOKEN = "yt_refresh_token"
    private const val KEY_YT_TOKEN_EXPIRY_MS = "yt_token_expiry_ms"
    private const val KEY_YT_CHANNEL_TITLE = "yt_channel_title"
    private const val KEY_GITHUB_REPO = "github_update_repo"
    private const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates"
    private const val KEY_AUTO_DOWNLOAD_UPDATES = "auto_download_updates"
    private const val KEY_CHANNEL_NICHE = "channel_niche"
    private const val KEY_TARGET_AUDIENCE = "target_audience"
    private const val KEY_BLOCKED_TOPICS = "blocked_topics"
    private const val KEY_APPROVED_LESSONS = "approved_lessons_json"
    private const val KEY_BRAND_LABEL = "brand_label"
    private const val KEY_AUTO_ROTATE_THEME = "auto_rotate_theme"
    private const val KEY_THEME_ROT_INDEX = "theme_rotation_index"
    private const val KEY_STUDIO_ASPECT_RATIO = "studio_aspect_ratio"
    private const val KEY_STUDIO_DURATION_SEC = "studio_duration_sec"
    private const val KEY_STUDIO_RESOLUTION = "studio_resolution"
    private const val KEY_STUDIO_VOICE_ID = "studio_voice_id"
    private const val KEY_STUDIO_LANGUAGE = "studio_language"
    private const val KEY_STUDIO_STYLE = "studio_style"
    private const val KEY_STUDIO_RECIPE_ID = "studio_recipe_id"
    private const val KEY_LOCKED_TTS_VOICE = "studio_locked_tts_voice"
    private const val KEY_AUTO_UPLOAD_ENABLED = "studio_auto_upload_enabled"
    private const val KEY_AUTO_UPLOAD_PRIVACY = "studio_auto_upload_privacy"
    private const val KEY_TOPIC_QUEUE_JSON = "topic_queue_json"
    private const val KEY_DAILY_AUTOPILOT_ENABLED = "daily_autopilot_enabled"
    private const val KEY_AUTOPILOT_LAST_DATE = "autopilot_last_run_date"
    private const val KEY_AUTOPILOT_CHIP_CURSOR = "autopilot_chip_cursor"
    private const val KEY_FB_PAGE_ID = "fb_page_id"
    private const val KEY_FB_PAGE_TOKEN = "fb_page_access_token"
    private const val KEY_AUTO_UPLOAD_FB = "auto_upload_facebook"
    private const val KEY_IG_USER_ID = "ig_user_id"
    private const val KEY_IG_ACCESS_TOKEN = "ig_access_token"
    private const val KEY_AUTO_UPLOAD_IG = "auto_upload_instagram"
    const val DEFAULT_GITHUB_REPO = "Rizwanami2/ai-shorts-studio"

    fun maskApiKey(raw: String): String {
      val trimmed = raw.trim()
      if (trimmed.length <= 8) return if (trimmed.isEmpty()) "Not set" else "****"
      return "${trimmed.take(4)}...${trimmed.takeLast(4)}"
    }
  }
}
