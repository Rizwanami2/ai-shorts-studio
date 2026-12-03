package com.aishorts.studio.network

import com.aishorts.studio.data.AppPreferences
import com.aishorts.studio.data.ChannelRecipes
import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class AiTextClient(
  private val preferences: AppPreferences,
  private val gemini: GeminiRestClient,
) {

  private val gson = Gson()
  private val jsonMedia = "application/json; charset=utf-8".toMediaType()
  private val http =
    OkHttpClient.Builder()
      .connectTimeout(25, TimeUnit.SECONDS)
      .readTimeout(120, TimeUnit.SECONDS)
      .build()

  suspend fun generateScriptPlan(
    topic: String,
    language: String,
    style: String,
    sceneCount: Int = 3,
    aspectRatio: String = "9:16",
    recipe: RecipePreset? = null,
    theme: VisualThemePreset? = null,
    ingestedSource: IngestedSource? = null,
  ): ScriptPlan {
    val provider = preferences.getTextProvider()
    val strategyContext = buildStrategyContext()
    val sourceBlock =
      ingestedSource?.let {
        """
        Ground facts in this source (${it.title} - ${it.url}):
        ${it.excerpt.take(3200)}
        """.trimIndent()
      }.orEmpty()
    val recipeLine =
      recipe?.takeIf { it.id != "custom" }?.let {
        "Channel Recipe (${it.name}): ${it.promptInstruction}"
      }.orEmpty()
    val themeLine =
      theme?.let { "Visual Theme (${it.label}): ${it.paletteDesc}" }.orEmpty()
    val formatLabel =
      if (aspectRatio == "16:9") "widescreen 16:9 YouTube video" else "vertical 9:16 YouTube Short"

    val prompt =
      """
      Create a high-retention $formatLabel plan about: $topic
      Language: $language
      Tone/Style: $style
      Number of scenes: $sceneCount
      $recipeLine
      $themeLine
      $strategyContext
      $sourceBlock

      Return ONLY valid JSON matching:
      {
        "hook": "punchy 1-sentence opening hook",
        "title": "catchy YouTube title under 65 chars${if (aspectRatio != "16:9") " with #Shorts" else ""}",
        "description": "2-sentence description with source context and CTA",
        "hashtags": ["${if (aspectRatio != "16:9") "Shorts" else "Mystery"}", "tag2", "tag3"],
        "video_prompt": "vivid $aspectRatio visual direction matching the theme with zero screen watermarks",
        "facebook_caption": "engaging Facebook Reels/Video caption ending with a theory question",
        "pinned_comment": "A/B choice pinned comment to spark replies",
        "scenes": [
          {
            "narration": "1 short spoken sentence (~3-4 seconds)",
            "visual_prompt": "vivid $aspectRatio scene visual description matching theme aesthetics",
            "caption_text": "max 5 words on-screen caption"
          }
        ]
      }
      """.trimIndent()

    val rawJson = requestJson(prompt)
    val parsed = gson.fromJson(rawJson, ScriptPlan::class.java)
    require(parsed.scenes.isNotEmpty() || parsed.title.isNotBlank()) {
      "AI returned an incomplete script plan."
    }
    return parsed.copy(
      recommended_ist_slot =
        parsed.recommended_ist_slot.ifBlank { ChannelRecipes.recommendedIstSlot(aspectRatio) },
      pinned_comment =
        parsed.pinned_comment.ifBlank {
          "What's your theory on $topic? A) Hidden real history B) Unexplained myth"
        },
      facebook_caption =
        parsed.facebook_caption.ifBlank {
          "${parsed.title.replace("#Shorts", "", ignoreCase = true).trim()} — What do you think?"
        },
    )
  }

  suspend fun regenerateSingleScene(
    topic: String,
    language: String,
    style: String,
    hook: String,
    sceneIndex: Int,
    currentScene: ScenePlan,
  ): ScenePlan {
    val prompt =
      """
      Rewrite Scene ${sceneIndex + 1} of a vertical YouTube Short about "$topic" (language: $language, style: $style).
      Opening hook: "$hook"
      Previous scene narration: "${currentScene.narration}"
      Make this scene fresher, punchier, and more engaging.
      Return ONLY valid JSON:
      {
        "narration": "1 short spoken sentence (~3-4 seconds)",
        "visual_prompt": "vivid vertical 9:16 scene visual description",
        "caption_text": "max 6 words on-screen caption"
      }
      """.trimIndent()
    return gson.fromJson(requestJson(prompt), ScenePlan::class.java)
  }

  suspend fun boostSeoMetadata(
    topic: String,
    title: String,
    description: String,
    hashtags: List<String>,
    hook: String,
  ): Pair<String, List<String>> {
    val prompt =
      """
      Optimize this YouTube Short title and hashtags for higher CTR and search discovery.
      Topic: $topic
      Hook: $hook
      Current title: $title
      Current description: $description
      Current hashtags: ${hashtags.joinToString(", ")}
      Rules:
      - Title under 65 characters, strong curiosity gap, clear meaning, include #Shorts if space permits.
      - Provide 5 to 8 relevant hashtags (always include "Shorts").
      Return ONLY valid JSON:
      {
        "title": "optimized title",
        "hashtags": ["Shorts", "tag2", "tag3", "tag4", "tag5"]
      }
      """.trimIndent()

    val root = JsonParser.parseString(requestJson(prompt)).asJsonObject
    val newTitle = root.get("title")?.asString?.trim().orEmpty().ifBlank { title }
    val newTags =
      if (root.has("hashtags") && root.get("hashtags").isJsonArray) {
        root.getAsJsonArray("hashtags").mapNotNull { el ->
          el?.takeIf { !it.isJsonNull }?.asString?.trim()?.removePrefix("#")?.takeIf { it.isNotEmpty() }
        }
      } else {
        hashtags
      }
    return newTitle to newTags
  }

  suspend fun analyzeOutlierAngle(item: OutlierVideoItem): String {
    val niche = preferences.getChannelNiche().ifBlank { "general YouTube Shorts" }
    val prompt =
      """
      Competitor video outperformed their median views by ${String.format("%.1f", item.multiplier)}x (${item.views} views vs ${item.medianViews} median).
      Title: "${item.title}"
      Channel: "${item.channelTitle}"
      Our niche: $niche

      Explain in 2 short sentences why this topic won attention and suggest 1 specific 9:16 Shorts hook angle we should make next.
      Return ONLY valid JSON: { "angle": "..." }
      """.trimIndent()
    val root = JsonParser.parseString(requestJson(prompt)).asJsonObject
    return root.get("angle")?.asString?.trim().orEmpty()
  }

  suspend fun triageComments(comments: List<CommentItem>): List<CommentItem> {
    if (comments.isEmpty()) return emptyList()
    val channelName = preferences.getYouTubeChannelTitle().ifBlank { "our channel" }
    val slice = comments.take(15)
    val commentsInput =
      slice.map { c ->
        mapOf(
          "commentId" to c.commentId,
          "videoTitle" to c.videoTitle,
          "author" to c.author,
          "text" to c.text.take(300),
        )
      }
    val prompt =
      """
      Triage these YouTube comments for $channelName.
      For each comment, classify category as one of: "question", "idea", "praise", "spam", "general".
      Write a friendly concise reply_draft (or empty string for spam).
      If the comment contains or inspires a great Shorts video idea, put it in "suggested_topic" (max 10 words), else null.
      Comments JSON:
      ${gson.toJson(commentsInput)}

      Return ONLY valid JSON:
      {
        "results": [
          {
            "commentId": "...",
            "category": "question|idea|praise|spam|general",
            "reply_draft": "...",
            "suggested_topic": "..."
          }
        ]
      }
      """.trimIndent()

    val root = JsonParser.parseString(requestJson(prompt)).asJsonObject
    val arr = root.getAsJsonArray("results") ?: return comments
    val byId = mutableMapOf<String, Triple<String, String, String?>>()
    for (el in arr) {
      if (!el.isJsonObject) continue
      val obj = el.asJsonObject
      val id = obj.get("commentId")?.asString ?: continue
      val cat = obj.get("category")?.takeIf { !it.isJsonNull }?.asString ?: "general"
      val reply = obj.get("reply_draft")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
      val idea = obj.get("suggested_topic")?.takeIf { !it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
      byId[id] = Triple(cat, reply, idea)
    }
    return comments.map { c ->
      val triaged = byId[c.commentId]
      if (triaged != null) {
        c.copy(
          category = triaged.first,
          replyDraft = triaged.second,
          suggestedTopic = triaged.third,
        )
      } else c
    }
  }

  suspend fun generateLearningLesson(summary: ChannelAnalyticsSummary): String {
    val videosSummary =
      summary.syncedVideos.take(12).joinToString("\n") { v ->
        "- \"${v.title}\": ${v.views} views, ${v.likes} likes, ${v.comments} comments"
      }
    val prompt =
      """
      Analyze these real YouTube Shorts performance numbers for channel "${summary.channelTitle}":
      Channel stats: ${summary.subscribers} subscribers, ${summary.totalViews} total views across ${summary.totalVideos} videos.
      Synced Shorts:
      ${videosSummary.ifBlank { "No synced Shorts metrics yet." }}

      Give 1 concrete, actionable content strategy lesson (1-2 sentences) the creator can approve to improve future Shorts retention and clicks.
      Return ONLY valid JSON: { "lesson": "..." }
      """.trimIndent()
    val root = JsonParser.parseString(requestJson(prompt)).asJsonObject
    return root.get("lesson")?.asString?.trim().orEmpty().ifBlank {
      "Focus hooks on specific curiosity gaps within the first 2 seconds and double down on your highest-view topic pattern."
    }
  }

  suspend fun translateShortPack(
    video: VideoItem,
    targetCode: String,
    targetName: String,
  ): TranslationPack {
    val dur = video.duration_seconds.coerceAtLeast(5.0).toInt()
    val prompt =
      """
      Translate and localize this YouTube Short metadata and create aligned SRT captions in $targetName ($targetCode).
      Original Title: ${video.title}
      Original Description: ${video.description}
      Topic: ${video.topic}
      Hashtags: ${video.hashtags.joinToString(", ")}
      Duration seconds: $dur

      Return ONLY valid JSON:
      {
        "title": "localized title under 65 chars including #Shorts",
        "description": "localized description under 300 chars",
        "hashtags": ["Shorts", "localizedTag1", "localizedTag2"],
        "srtCaptions": "1\n00:00:00,000 --> 00:00:04,000\n...\n\n2\n00:00:04,000 --> 00:00:${String.format("%02d", dur)},000\n..."
      }
      """.trimIndent()
    val root = JsonParser.parseString(requestJson(prompt)).asJsonObject
    val localizedTags =
      root.getAsJsonArray("hashtags")?.mapNotNull { el ->
        el?.takeIf { !it.isJsonNull }?.asString?.trim()?.removePrefix("#")?.takeIf { it.isNotEmpty() }
      } ?: listOf("Shorts")
    return TranslationPack(
      languageCode = targetCode,
      languageName = targetName,
      title = root.get("title")?.asString?.trim().orEmpty().ifBlank { video.title },
      description = root.get("description")?.asString?.trim().orEmpty().ifBlank { video.description },
      hashtags = localizedTags,
      srtCaptions = root.get("srtCaptions")?.asString?.trim().orEmpty(),
    )
  }

  private fun buildStrategyContext(): String {
    val parts = mutableListOf<String>()
    preferences.getChannelNiche().takeIf { it.isNotEmpty() }?.let { parts.add("Channel Niche: $it") }
    preferences.getTargetAudience().takeIf { it.isNotEmpty() }?.let { parts.add("Target Audience: $it") }
    preferences.getBlockedTopics().takeIf { it.isNotEmpty() }?.let { parts.add("Avoid topics: $it") }
    val lessons = preferences.getApprovedLessons()
    if (lessons.isNotEmpty()) {
      parts.add("Approved channel lessons to apply: ${lessons.joinToString("; ")}")
    }
    return parts.joinToString("\n")
  }

  private suspend fun requestJson(prompt: String): String {
    val provider = preferences.getTextProvider()
    val customModel = preferences.getCustomTextModel()
    val model = customModel.ifBlank { provider.defaultModel }
    val apiKey = preferences.getProviderApiKey(provider)

    if (provider == AiTextProvider.GEMINI) {
      val raw = gemini.generateJsonText(apiKey = apiKey, prompt = prompt, model = model)
      return extractJsonBlock(raw)
    }

    require(apiKey.isNotBlank()) {
      "${provider.label} API Key is not set. Add it in Settings or switch Text Provider to Gemini."
    }
    val endpoint =
      when (provider) {
        AiTextProvider.OPENAI -> "https://api.openai.com/v1/chat/completions"
        AiTextProvider.OPENROUTER -> "https://openrouter.ai/api/v1/chat/completions"
        AiTextProvider.DEEPSEEK -> "https://api.deepseek.com/chat/completions"
        AiTextProvider.GEMINI -> error("unreachable")
      }
    return callOpenAiCompatible(endpoint, apiKey, model, prompt)
  }

  private suspend fun callOpenAiCompatible(
    endpoint: String,
    apiKey: String,
    model: String,
    prompt: String,
  ): String =
    withContext(Dispatchers.IO) {
      val payload =
        JSONObject().apply {
          put("model", model)
          put("response_format", JSONObject().put("type", "json_object"))
          put(
            "messages",
            JSONArray().apply {
              put(JSONObject().put("role", "system").put("content", "Return strictly valid JSON only."))
              put(JSONObject().put("role", "user").put("content", prompt))
            },
          )
        }
      val req =
        Request.Builder()
          .url(endpoint)
          .header("Authorization", "Bearer $apiKey")
          .header("HTTP-Referer", "https://github.com/aishorts-studio")
          .post(payload.toString().toRequestBody(jsonMedia))
          .build()

      val raw =
        http.newCall(req).execute().use { resp ->
          val bodyStr = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            error("Text AI failed (${resp.code}): ${bodyStr.take(220)}")
          }
          bodyStr
        }

      val root = JSONObject(raw)
      val content =
        root.optJSONArray("choices")
          ?.optJSONObject(0)
          ?.optJSONObject("message")
          ?.optString("content")
          .orEmpty()
      require(content.isNotBlank()) { "AI provider returned empty JSON message." }
      extractJsonBlock(content)
    }

  companion object {
    fun extractJsonBlock(raw: String): String {
      val stripped =
        raw.trim()
          .removePrefix("```json")
          .removePrefix("```JSON")
          .removePrefix("```")
          .removeSuffix("```")
          .trim()
      val start = stripped.indexOf('{')
      val end = stripped.lastIndexOf('}')
      return if (start >= 0 && end > start) stripped.substring(start, end + 1) else stripped
    }
  }
}
