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
import kotlin.math.roundToInt

data class ScriptDurationProfile(
  val durationSeconds: Int,
  val chapterDurations: List<Int>,
  val sceneCount: Int,
  val wordsPerScene: List<Int>,
  val totalWordBudget: Int,
  val pacingTier: String,
)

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

  suspend fun generateAutoScriptForDuration(
    topic: String,
    durationSec: Int,
    language: String,
    style: String,
    aspectRatio: String = "9:16",
    recipe: RecipePreset? = null,
    theme: VisualThemePreset? = null,
    onProgress: (String) -> Unit = {},
  ): ScriptPlan {
    val profile = computeDurationScriptProfile(durationSec)
    return if (profile.chapterDurations.size > 1) {
      generateLongFormPlan(
        topic = topic,
        language = language,
        style = style,
        chapterDurations = profile.chapterDurations,
        aspectRatio = aspectRatio,
        recipe = recipe,
        theme = theme,
        onProgress = onProgress,
      )
    } else {
      onProgress("Writing ${profile.durationSeconds}s script (${profile.totalWordBudget}w target)...")
      generateScriptPlan(
        topic = topic,
        language = language,
        style = style,
        sceneCount = profile.sceneCount,
        aspectRatio = aspectRatio,
        recipe = recipe,
        theme = theme,
        durationSec = profile.durationSeconds,
      )
    }
  }

  suspend fun generateScriptPlan(
    topic: String,
    language: String,
    style: String,
    sceneCount: Int = 3,
    aspectRatio: String = "9:16",
    recipe: RecipePreset? = null,
    theme: VisualThemePreset? = null,
    ingestedSource: IngestedSource? = null,
    durationSec: Int = 15,
  ): ScriptPlan {
    val clampedDur = durationSec.coerceIn(3, GeminiRestClient.MAX_LONG_VIDEO_SECONDS)
    val profile = computeDurationScriptProfile(clampedDur)
    val targetScenes = sceneCount.coerceAtLeast(1)
    val avgWordsPerScene = maxOf(7, profile.totalWordBudget / targetScenes)
    val isShortForm = aspectRatio != "16:9" && clampedDur <= 180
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
      when {
        aspectRatio == "16:9" -> "widescreen 16:9 YouTube video"
        isShortForm -> "vertical 9:16 YouTube Short"
        else -> "vertical 9:16 long-form YouTube video"
      }

    val prompt =
      """
      Create a high-retention $formatLabel plan about: $topic
      Exact target video duration: ${clampedDur}s (${profile.pacingTier}, total spoken budget ~${profile.totalWordBudget} words at natural ~2.1 words/sec pacing)
      Language: $language
      Tone/Style: $style
      Number of scenes: $targetScenes (~$avgWordsPerScene spoken words per scene so narration finishes 0.5-1s cleanly without clipped words)
      $recipeLine
      $themeLine
      $strategyContext
      $sourceBlock

      Return ONLY valid JSON matching:
      {
        "hook": "punchy 1-sentence opening hook",
        "title": "catchy YouTube title under 65 chars${if (isShortForm) " with #Shorts" else ""}",
        "description": "2-sentence YouTube description tailored for a ${clampedDur}s watch session with CTA",
        "hashtags": ["${if (isShortForm) "Shorts" else "Mystery"}", "tag2", "tag3"],
        "video_prompt": "vivid $aspectRatio visual direction matching the theme with zero screen watermarks",
        "facebook_caption": "engaging Facebook Reels/Video caption ending with a theory question",
        "pinned_comment": "A/B choice pinned comment to spark replies",
        "sound_design_summary": "cohesive voice pace, music instrumentation, and ambient soundscape direction",
        "recommended_voice_id": "charon|onyx|baritone|blend|adam (pick charon for calm informative/documentary/mystery authority)",
        "recommended_theme_id": "blueprint|torchlight|telegraph|crimson|sonar|copper",
        "thumbnail_prompt": "high-contrast dramatic focal YouTube thumbnail visual composition with strong silhouette/artifact lighting and zero text overlays",
        "scenes": [
          {
            "narration": "spoken narration (~$avgWordsPerScene words) precisely timed for one segment of the ${clampedDur}s video",
            "visual_prompt": "vivid $aspectRatio scene visual description matching theme aesthetics",
            "caption_text": "max 5 words on-screen caption",
            "sfx_cue": "specific sound effects synced to the visuals (e.g. heavy iron hatch slam, Geiger counter clicks)",
            "music_cue": "mood and instrumentation shift for this scene",
            "camera_motion": "lens choice and camera movement (e.g. slow dolly push-in, low-angle orbital sweep)",
            "use_image_to_video": false,
            "image_prompt": "vivid still frame description with zero text overlays when use_image_to_video is true, else empty string"
          }
        ]
      }
      Produce EXACTLY $targetScenes objects inside "scenes".
      Guidance for autonomous creative direction:
      - recommended_voice_id: choose the best fit from "charon", "onyx", "baritone", "blend", "adam" (use "charon" for calm informative, documentary, or mystery authority).
      - recommended_theme_id: choose the best fit from "blueprint", "torchlight", "telegraph", "crimson", "sonar", "copper".
      - use_image_to_video: set true for scenes where generating a detailed hero still keyframe first and animating it via Image-to-Video improves subject clarity or consistency; when true, write a vivid still-frame image_prompt with zero text overlays.
      """.trimIndent()

    val rawJson = requestJson(prompt)
    val parsed = gson.fromJson(rawJson, ScriptPlan::class.java)
    require(parsed.scenes.isNotEmpty() || parsed.title.isNotBlank()) {
      "AI returned an incomplete script plan."
    }
    return normalizeScriptPlan(
      plan = parsed,
      scenes = parsed.scenes.mapIndexed { idx, scene -> normalizeScene(scene, idx + 1, topic) },
      aspectRatio = aspectRatio,
      theme = theme,
      targetDurationSec = clampedDur,
      defaultPinned = "What's your theory on $topic? A) Hidden real history B) Unexplained myth",
      defaultFacebook = "${parsed.title.replace("#Shorts", "", ignoreCase = true).trim()} — What do you think?",
    )
  }

  /**
   * Generates a coherent multi-chapter ScriptPlan (up to 40 chapters / 10 minutes) in batches
   * of up to 10 chapters per LLM call so long scripts never exceed JSON output token limits.
   */
  suspend fun generateLongFormPlan(
    topic: String,
    language: String,
    style: String,
    chapterDurations: List<Int>,
    aspectRatio: String = "16:9",
    recipe: RecipePreset? = null,
    theme: VisualThemePreset? = null,
    ingestedSource: IngestedSource? = null,
    onProgress: (String) -> Unit = {},
  ): ScriptPlan {
    val totalChapters = chapterDurations.size.coerceAtLeast(1)
    val totalSec = chapterDurations.sum()
    val profile = computeDurationScriptProfile(totalSec)
    if (totalChapters <= 10) {
      onProgress("Writing ${totalChapters}-chapter script (${totalSec}s, ~${profile.totalWordBudget}w)...")
      return generateScriptPlan(
        topic =
          "$topic (structure into $totalChapters distinct sequential chapters paced for ${totalSec}s total: ${
            chapterDurations.mapIndexed { i, d -> "Ch${i + 1}=${d}s (~${profile.wordsPerScene.getOrElse(i) { 32 }}w)" }
              .joinToString(", ")
          })",
        language = language,
        style = style,
        sceneCount = totalChapters,
        aspectRatio = aspectRatio,
        recipe = recipe,
        theme = theme,
        ingestedSource = ingestedSource,
        durationSec = totalSec,
      )
    }

    val strategyContext = buildStrategyContext()
    val sourceBlock =
      ingestedSource?.let {
        "Ground facts in this source (${it.title} - ${it.url}):\n${it.excerpt.take(3200)}"
      }.orEmpty()
    val recipeLine =
      recipe?.takeIf { it.id != "custom" }?.let {
        "Channel Recipe (${it.name}): ${it.promptInstruction}"
      }.orEmpty()
    val themeLine = theme?.let { "Visual Theme (${it.label}): ${it.paletteDesc}" }.orEmpty()
    val totalMinutes = String.format("%.1f", totalSec / 60.0)
    val formatLabel =
      if (aspectRatio == "16:9") "widescreen 16:9 long-form YouTube video" else "vertical 9:16 series video"

    val batchSize = 10
    val allScenes = mutableListOf<ScenePlan>()
    var basePlan: ScriptPlan? = null
    var offset = 0

    while (offset < totalChapters) {
      val count = minOf(batchSize, totalChapters - offset)
      val startNum = offset + 1
      val endNum = offset + count
      val batchDurLines =
        (0 until count).joinToString(", ") { i ->
          val chSec = chapterDurations[offset + i]
          val chWords = profile.wordsPerScene.getOrElse(offset + i) { (chSec * 2.4).roundToInt() }
          "Ch${startNum + i}=${chSec}s (~${chWords}w)"
        }
      onProgress("Writing script chapters $startNum–$endNum of $totalChapters (${totalMinutes}m)...")

      if (offset == 0) {
        val firstPrompt =
          """
          Create Part 1 (chapters $startNum to $endNum out of $totalChapters total chapters, ~$totalMinutes min / ${totalSec}s overall, ~${profile.totalWordBudget} words total, ${profile.pacingTier}) of a cohesive $formatLabel about: $topic
          Chapter timing & word targets: $batchDurLines
          Language: $language
          Tone/Style: $style
          $recipeLine
          $themeLine
          $strategyContext
          $sourceBlock

          Return ONLY valid JSON matching:
          {
            "hook": "compelling 1-sentence opening hook for the whole video",
            "title": "catchy YouTube title under 70 chars",
            "description": "2-sentence description with context and CTA",
            "hashtags": ["Documentary", "Story", "tag3", "tag4"],
            "video_prompt": "vivid $aspectRatio overall visual art direction with zero watermarks",
            "facebook_caption": "engaging caption ending with a question",
            "pinned_comment": "A/B choice pinned comment to spark replies",
            "sound_design_summary": "cohesive voice pace, music instrumentation, and ambient soundscape direction across chapters",
            "recommended_voice_id": "charon|onyx|baritone|blend|adam (pick charon for calm informative/documentary/mystery authority)",
            "recommended_theme_id": "blueprint|torchlight|telegraph|crimson|sonar|copper",
            "thumbnail_prompt": "high-contrast dramatic focal YouTube thumbnail visual composition matching the video topic with zero text overlays",
            "scenes": [
              {
                "narration": "clear spoken voiceover hitting that chapter's target word count (~2.4 words/sec)",
                "visual_prompt": "vivid $aspectRatio cinematic scene description continuous with previous chapter",
                "caption_text": "max 5 words chapter beat caption",
                "sfx_cue": "specific sound effects synced to chapter visuals",
                "music_cue": "mood and instrumentation shift for this chapter",
                "camera_motion": "lens choice and camera movement",
                "use_image_to_video": false,
                "image_prompt": "vivid still frame description with zero text overlays when use_image_to_video is true, else empty string"
              }
            ]
          }
          Choose recommended_voice_id from "charon", "onyx", "baritone", "blend", "adam" (use "charon" for calm informative/documentary/mystery authority) and recommended_theme_id from "blueprint", "torchlight", "telegraph", "crimson", "sonar", "copper". Set use_image_to_video true for chapters where a detailed hero still keyframe animated via Image-to-Video improves subject clarity/consistency, and supply image_prompt with zero text overlays.
          Produce EXACTLY $count objects inside "scenes".
          """.trimIndent()
        val raw = requestJson(firstPrompt)
        val parsed = gson.fromJson(raw, ScriptPlan::class.java)
        require(parsed.scenes.isNotEmpty() || parsed.title.isNotBlank()) {
          "AI returned an incomplete long-form script."
        }
        basePlan = parsed
        val batchScenes = normalizeBatchScenes(parsed.scenes, count, startNum, topic)
        allScenes.addAll(batchScenes)
      } else {
        val prevTail =
          allScenes.takeLast(3).mapIndexed { idx, s ->
            "Ch${startNum - minOf(3, allScenes.size) + idx}: ${s.narration}"
          }.joinToString("\n")
        val soundDirection =
          basePlan?.sound_design_summary?.takeIf { !it.isNullOrBlank() }?.let {
            "Overall sound design direction: $it"
          }.orEmpty()
        val nextPrompt =
          """
          Continue the $formatLabel titled "${basePlan?.title.orEmpty().ifBlank { topic }}" about: $topic
          Write Part ${(offset / batchSize) + 1}: chapters $startNum to $endNum out of $totalChapters total chapters (${totalMinutes}m total).
          ${if (endNum == totalChapters) "Include a strong wrap-up and call-to-action in chapter $endNum." else "Maintain smooth narrative momentum toward upcoming chapters."}
          Chapter timing & word targets: $batchDurLines
          Language: $language
          Tone/Style: $style
          $themeLine
          $soundDirection

          Recent narrative context:
          $prevTail

          Return ONLY valid JSON:
          {
            "scenes": [
              {
                "narration": "clear spoken voiceover hitting that chapter's target word count (~2.4 words/sec) continuing seamlessly",
                "visual_prompt": "vivid $aspectRatio cinematic visual description matching earlier style",
                "caption_text": "max 5 words chapter beat caption",
                "sfx_cue": "specific sound effects synced to chapter visuals",
                "music_cue": "mood and instrumentation shift for this chapter",
                "camera_motion": "lens choice and camera movement",
                "use_image_to_video": false,
                "image_prompt": "vivid still frame description with zero text overlays when use_image_to_video is true, else empty string"
              }
            ]
          }
          Set use_image_to_video true for chapters where a detailed hero still keyframe animated via Image-to-Video improves subject clarity/consistency, and populate image_prompt with zero text overlays.
          Produce EXACTLY $count objects inside "scenes".
          """.trimIndent()
        val raw = requestJson(nextPrompt)
        val parsed = gson.fromJson(raw, ScriptPlan::class.java)
        val batchScenes = normalizeBatchScenes(parsed.scenes, count, startNum, topic)
        allScenes.addAll(batchScenes)
      }
      offset += count
    }

    val plan =
      basePlan ?: ScriptPlan(
        hook = topic,
        title = topic.take(65),
        description = "Explore the story of $topic.",
        video_prompt = "Create an engaging $aspectRatio video about $topic.",
      )
    return normalizeScriptPlan(
      plan = plan,
      scenes = allScenes,
      aspectRatio = aspectRatio,
      theme = theme,
      targetDurationSec = totalSec,
      defaultPinned = "Which chapter of $topic surprised you most? Reply below!",
      defaultFacebook = "${plan.title.trim()} — Which part stood out most?",
    )
  }

  private fun normalizeBatchScenes(
    scenes: List<ScenePlan>,
    expectedCount: Int,
    startChapterNum: Int,
    topic: String,
  ): List<ScenePlan> {
    val normalized =
      scenes.take(expectedCount).mapIndexed { idx, scene ->
        normalizeScene(scene, startChapterNum + idx, topic)
      }.toMutableList()
    while (normalized.size < expectedCount) {
      val chNum = startChapterNum + normalized.size
      normalized.add(
        ScenePlan(
          narration = "Chapter $chNum explores a deeper perspective on $topic with crisp visual storytelling.",
          visual_prompt = "Cinematic atmospheric shot continuing chapter $chNum on $topic, rich lighting, zero text watermarks",
          caption_text = "Chapter $chNum",
          sfx_cue = "Subtle atmospheric transition swell and crisp environmental foley",
          music_cue = "Steady cinematic underscore maintaining narrative momentum",
          camera_motion = "Smooth slow dolly push-in",
        ),
      )
    }
    return normalized
  }

  private fun normalizeScene(
    scene: ScenePlan,
    sceneNumber: Int,
    topic: String,
  ): ScenePlan {
    val sfx =
      scene.sfx_cue.takeIf { !it.isNullOrBlank() }
        ?: "Subtle atmospheric transition swell and crisp environmental foley"
    val music =
      scene.music_cue.takeIf { !it.isNullOrBlank() }
        ?: "Low cinematic underscore matching scene tension"
    val camera =
      scene.camera_motion.takeIf { !it.isNullOrBlank() }
        ?: "Smooth slow cinematic push-in"
    val useI2V = scene.use_image_to_video
    val imgPrompt =
      if (useI2V && scene.image_prompt.isNullOrBlank()) {
        val base = scene.visual_prompt.takeIf { !it.isNullOrBlank() } ?: "Scene $sceneNumber on $topic"
        "$base, ultra-clean photorealistic hero keyframe, zero text overlays"
      } else {
        scene.image_prompt.takeIf { !it.isNullOrBlank() }.orEmpty()
      }
    return scene.copy(
      sfx_cue = sfx,
      music_cue = music,
      camera_motion = camera,
      use_image_to_video = useI2V,
      image_prompt = imgPrompt,
    )
  }

  private fun normalizeScriptPlan(
    plan: ScriptPlan,
    scenes: List<ScenePlan>,
    aspectRatio: String,
    theme: VisualThemePreset?,
    targetDurationSec: Int,
    defaultPinned: String,
    defaultFacebook: String,
  ): ScriptPlan {
    val validVoices = setOf("charon", "onyx", "baritone", "blend", "adam")
    val validThemes = setOf("blueprint", "torchlight", "telegraph", "crimson", "sonar", "copper")
    val pickedTheme =
      plan.recommended_theme_id
        .takeIf { !it.isNullOrBlank() }
        ?.trim()
        ?.lowercase()
        ?.takeIf { it in validThemes }
        ?: theme?.id
        ?: "blueprint"
    val pickedVoice =
      plan.recommended_voice_id
        .takeIf { !it.isNullOrBlank() }
        ?.trim()
        ?.lowercase()
        ?.takeIf { it in validVoices }
        ?: theme?.recommendedVoiceId?.takeIf { it in validVoices }
        ?: "charon"
    val soundSummary =
      plan.sound_design_summary.takeIf { !it.isNullOrBlank() }
        ?: "Clear studio narration paced cleanly over atmospheric underscore and crisp timed SFX."
    val thumbPrompt =
      plan.thumbnail_prompt.takeIf { !it.isNullOrBlank() }
        ?: "Dramatic high-contrast YouTube thumbnail focal artwork for ${plan.title.ifBlank { "this story" }}, crisp rim lighting, zero text overlays"
    val chapters = GeminiRestClient.computeChapterDurations(targetDurationSec)
    val enrichedDescription =
      appendChapterTimestampsIfNeeded(
        description = plan.description.ifBlank { "Explore the full story." },
        chapterDurations = chapters,
        scenes = scenes,
      )
    return plan.copy(
      description = enrichedDescription,
      recommended_ist_slot =
        plan.recommended_ist_slot.takeIf { !it.isNullOrBlank() }
          ?: ChannelRecipes.recommendedIstSlot(aspectRatio),
      pinned_comment =
        plan.pinned_comment.takeIf { !it.isNullOrBlank() } ?: defaultPinned,
      facebook_caption =
        plan.facebook_caption.takeIf { !it.isNullOrBlank() } ?: defaultFacebook,
      sound_design_summary = soundSummary,
      recommended_voice_id = pickedVoice,
      recommended_theme_id = pickedTheme,
      thumbnail_prompt = thumbPrompt,
      target_duration_seconds = targetDurationSec,
      scenes = scenes,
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
        "caption_text": "max 6 words on-screen caption",
        "sfx_cue": "specific sound effects synced to the visuals",
        "music_cue": "mood and instrumentation shift for this scene",
        "camera_motion": "lens choice and camera movement",
        "use_image_to_video": false,
        "image_prompt": "vivid still frame description with zero text overlays when use_image_to_video is true, else empty string"
      }
      Set use_image_to_video true if generating a detailed hero still keyframe first and animating it via Image-to-Video improves subject clarity/consistency; when true, include a vivid image_prompt with zero text overlays.
      """.trimIndent()
    val parsed = gson.fromJson(requestJson(prompt), ScenePlan::class.java)
    return normalizeScene(parsed, sceneIndex + 1, topic)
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

  suspend fun generateMetadataForUploadedVideo(
    topicOrHint: String,
    aspectRatio: String,
    durationSeconds: Double,
  ): Triple<String, String, List<String>> {
    val cleanHint = topicOrHint.trim().ifBlank { "engaging video" }
    val isShortForm = aspectRatio != "16:9" && durationSeconds in 0.1..180.0
    val formatLabel = if (isShortForm) "YouTube Short (9:16)" else "YouTube video ($aspectRatio)"
    val prompt =
      """
      Write viral YouTube metadata for this uploaded $formatLabel (~${durationSeconds.toInt().coerceAtLeast(1)}s).
      Video hint / topic: "$cleanHint"
      Rules:
      - title: catchy, high-CTR under 68 chars${if (isShortForm) " (include #Shorts if room)" else ""}.
      - description: 2 punchy, engaging sentences with a viewer CTA.
      - hashtags: 6 to 8 relevant tags without #${if (isShortForm) " (must include Shorts)" else ""}.
      Return ONLY valid JSON:
      {
        "title": "...",
        "description": "...",
        "hashtags": ["Shorts", "tag2", "tag3"]
      }
      """.trimIndent()

    val root = JsonParser.parseString(requestJson(prompt)).asJsonObject
    val title = root.get("title")?.asString?.trim().orEmpty().ifBlank { cleanHint.take(70) }
    val desc = root.get("description")?.asString?.trim().orEmpty()
    val tags =
      if (root.has("hashtags") && root.get("hashtags").isJsonArray) {
        root.getAsJsonArray("hashtags").mapNotNull { el ->
          el?.takeIf { !it.isJsonNull }?.asString?.trim()?.removePrefix("#")?.takeIf { it.isNotEmpty() }
        }
      } else {
        if (isShortForm) listOf("Shorts") else emptyList()
      }
    return Triple(title, desc, tags)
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
    fun computeDurationScriptProfile(totalSeconds: Int): ScriptDurationProfile {
      val clamped = totalSeconds.coerceIn(3, GeminiRestClient.MAX_LONG_VIDEO_SECONDS)
      val chapters = GeminiRestClient.computeChapterDurations(clamped)
      return if (chapters.size <= 1) {
        val scenes =
          when {
            clamped <= 6 -> 1
            clamped <= 11 -> 2
            else -> 3
          }
        val baseWords = maxOf(6, ((clamped * 2.1).roundToInt() / scenes))
        val words = List(scenes) { baseWords }
        ScriptDurationProfile(
          durationSeconds = clamped,
          chapterDurations = chapters,
          sceneCount = scenes,
          wordsPerScene = words,
          totalWordBudget = words.sum(),
          pacingTier = "Punchy Fast-Hook Short (${clamped}s)",
        )
      } else {
        val words = chapters.map { chSec -> (chSec * 2.1).roundToInt().coerceIn(6, 33) }
        val tier =
          when {
            clamped <= 45 -> "Tight Multi-Beat Narrative (${clamped}s)"
            clamped <= 150 -> "Structured Deep-Dive (${clamped / 60}m)"
            else -> "Full Documentary Arc (${clamped / 60}m)"
          }
        ScriptDurationProfile(
          durationSeconds = clamped,
          chapterDurations = chapters,
          sceneCount = chapters.size,
          wordsPerScene = words,
          totalWordBudget = words.sum(),
          pacingTier = tier,
        )
      }
    }

    fun formatChapterTimestamps(
      chapterDurations: List<Int>,
      scenes: List<ScenePlan>,
    ): String {
      if (chapterDurations.size <= 1 || scenes.isEmpty()) return ""
      var elapsed = 0
      val lines = mutableListOf<String>()
      for (i in chapterDurations.indices) {
        val mins = elapsed / 60
        val secs = elapsed % 60
        val stamp = String.format("%02d:%02d", mins, secs)
        val label =
          scenes.getOrNull(i)?.caption_text?.trim()?.takeIf { it.isNotEmpty() }
            ?: "Chapter ${i + 1}"
        lines.add("$stamp $label")
        elapsed += chapterDurations[i]
      }
      return "Chapters:\n${lines.joinToString("\n")}"
    }

    fun appendChapterTimestampsIfNeeded(
      description: String,
      chapterDurations: List<Int>,
      scenes: List<ScenePlan>,
    ): String {
      val clean = description.trim()
      if (chapterDurations.size <= 1 || clean.contains("00:00")) return clean
      val block = formatChapterTimestamps(chapterDurations, scenes)
      return if (block.isBlank()) clean else listOf(clean, block).filter { it.isNotBlank() }.joinToString("\n\n")
    }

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
