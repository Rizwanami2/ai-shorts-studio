package com.aishorts.studio.data

import android.content.Context
import android.content.SharedPreferences
import com.aishorts.studio.network.AiTextProvider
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
    const val DEFAULT_GITHUB_REPO = "Rizwanami2/ai-shorts-studio"

    fun maskApiKey(raw: String): String {
      val trimmed = raw.trim()
      if (trimmed.length <= 8) return if (trimmed.isEmpty()) "Not set" else "****"
      return "${trimmed.take(4)}...${trimmed.takeLast(4)}"
    }
  }
}
