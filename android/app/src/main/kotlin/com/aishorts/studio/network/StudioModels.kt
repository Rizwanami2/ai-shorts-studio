package com.aishorts.studio.network

enum class AiTextProvider(val id: String, val label: String, val defaultModel: String) {
  GEMINI("gemini", "Gemini (Default)", "gemini-4-hydrogen"),
  OPENAI("openai", "OpenAI", "gpt-4o-mini"),
  OPENROUTER("openrouter", "OpenRouter", "google/gemini-2.5-flash"),
  DEEPSEEK("deepseek", "DeepSeek", "deepseek-chat");

  companion object {
    fun fromId(raw: String?): AiTextProvider =
      entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) } ?: GEMINI
  }
}

data class VisualThemePreset(
  val id: String,
  val label: String,
  val paletteDesc: String,
  val recommendedVoiceId: String,
  val accentHex: Int,
  val accentSecondaryHex: Int,
  val tintBgHex: Int,
)

data class VoicePreset(
  val id: String,
  val label: String,
  val promptCue: String,
  val geminiTtsVoiceName: String = "Charon",
)

data class ScenePlan(
  val narration: String,
  val visual_prompt: String,
  val caption_text: String,
  val sfx_cue: String = "",
  val music_cue: String = "",
  val camera_motion: String = "",
  val use_image_to_video: Boolean = false,
  val image_prompt: String = "",
)

data class ScriptPlan(
  val hook: String,
  val title: String,
  val description: String,
  val hashtags: List<String> = emptyList(),
  val video_prompt: String,
  val scenes: List<ScenePlan> = emptyList(),
  val facebook_caption: String = "",
  val pinned_comment: String = "",
  val recommended_ist_slot: String = "",
  val sound_design_summary: String = "",
  val recommended_voice_id: String = "",
  val recommended_theme_id: String = "",
  val thumbnail_prompt: String = "",
  val target_duration_seconds: Int = 0,
)

data class VideoItem(
  val id: String,
  val title: String,
  val description: String = "",
  val hashtags: List<String> = emptyList(),
  val topic: String,
  val mode: String,
  val duration_seconds: Double,
  val resolution: String,
  val aspect_ratio: String = "9:16",
  val template_used: String = "blueprint",
  val voice_used: String = "auto",
  val language: String = "en",
  val created_at: String,
  val file_path: String,
  val thumbnail_path: String? = null,
  val cover_path: String? = null,
  val interaction_id: String? = null,
  val youtube_video_id: String? = null,
  val youtube_url: String? = null,
  val facebook_post_id: String? = null,
  val facebook_url: String? = null,
  val instagram_media_id: String? = null,
  val instagram_url: String? = null,
  val facebook_caption: String = "",
  val pinned_comment: String = "",
  val recommended_ist_slot: String = "",
  val file_size_bytes: Long = 0L,
)

data class YouTubeClientConfig(
  val clientId: String,
  val clientSecret: String?,
)

data class YouTubeStatus(
  val hasClientSecrets: Boolean,
  val isAuthorized: Boolean,
  val channelTitle: String?,
)

data class YouTubeUploadResult(
  val videoId: String,
  val shortsUrl: String,
  val thumbnailUploaded: Boolean = false,
  val thumbnailMessage: String? = null,
)

data class RecipePreset(
  val id: String,
  val name: String,
  val style: String,
  val defaultTopicHint: String,
  val promptInstruction: String,
)

data class IngestedSource(
  val url: String,
  val title: String,
  val sourceType: String,
  val excerpt: String,
)

data class SeoCheckItem(
  val label: String,
  val passed: Boolean,
  val tip: String,
)

data class SeoAuditResult(
  val score: Int,
  val checks: List<SeoCheckItem>,
  val suggestedTitle: String? = null,
  val suggestedTags: List<String> = emptyList(),
)

data class OutlierVideoItem(
  val videoId: String,
  val title: String,
  val channelTitle: String,
  val views: Long,
  val likes: Long,
  val medianViews: Long,
  val multiplier: Double,
  val publishedAt: String,
  val url: String,
  val isOutlier: Boolean,
  val aiAngle: String? = null,
)

data class OutlierReport(
  val channelTitle: String,
  val medianViews: Long,
  val totalScanned: Int,
  val items: List<OutlierVideoItem>,
)

data class CommentItem(
  val commentId: String,
  val videoId: String,
  val videoTitle: String,
  val author: String,
  val text: String,
  val publishedAt: String,
  val category: String = "general",
  val replyDraft: String = "",
  val suggestedTopic: String? = null,
  val replyPosted: Boolean = false,
)

data class SyncedVideoStats(
  val localId: String,
  val youtubeVideoId: String,
  val title: String,
  val views: Long,
  val likes: Long,
  val comments: Long,
)

data class ChannelAnalyticsSummary(
  val channelTitle: String,
  val subscribers: Long,
  val totalViews: Long,
  val totalVideos: Long,
  val syncedVideos: List<SyncedVideoStats>,
)

data class TranslationPack(
  val languageCode: String,
  val languageName: String,
  val title: String,
  val description: String,
  val hashtags: List<String>,
  val srtCaptions: String,
)

data class AppUpdateInfo(
  val repoSlug: String,
  val currentVersion: String,
  val latestVersion: String,
  val tagName: String,
  val releaseName: String,
  val releaseNotes: String,
  val apkName: String?,
  val apkDownloadUrl: String?,
  val apkSizeBytes: Long,
  val apkSha256: String? = null,
  val htmlUrl: String,
  val isUpdateAvailable: Boolean,
)

data class QueuedTopic(
  val id: String,
  val topic: String,
  val durationSec: Int = 60,
  val aspectRatio: String = "9:16",
  val voiceId: String = "charon",
  val addedAt: String = "",
)
