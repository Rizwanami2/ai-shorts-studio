package com.aishorts.studio.data

import com.aishorts.studio.network.RecipePreset
import com.aishorts.studio.network.SeoAuditResult
import com.aishorts.studio.network.SeoCheckItem
import com.aishorts.studio.network.VideoItem
import com.aishorts.studio.network.VisualThemePreset
import com.aishorts.studio.network.VoicePreset

object ChannelRecipes {

  val VISUAL_THEMES: List<VisualThemePreset> =
    listOf(
      VisualThemePreset(
        id = "blueprint",
        label = "Blueprint Cyan",
        paletteDesc = "deep navy blueprint aesthetics, glowing cyan schematic light, aged brass accents",
        recommendedVoiceId = "charon",
        accentHex = 0xFF4BD7FF.toInt(),
        accentSecondaryHex = 0xFFEBC35F.toInt(),
        tintBgHex = 0xFF06101A.toInt(),
      ),
      VisualThemePreset(
        id = "torchlight",
        label = "Torchlight Stone",
        paletteDesc = "warm subterranean torchlight, carved ancient sandstone shadows, golden amber highlights",
        recommendedVoiceId = "baritone",
        accentHex = 0xFFFFA83C.toInt(),
        accentSecondaryHex = 0xFFFFE1A5.toInt(),
        tintBgHex = 0xFF180E08.toInt(),
      ),
      VisualThemePreset(
        id = "telegraph",
        label = "Telegraph Noir",
        paletteDesc = "stormy ocean noir atmosphere, cold steel blue contrast, dramatic crimson alert glints",
        recommendedVoiceId = "charon",
        accentHex = 0xFFAAD2EB.toInt(),
        accentSecondaryHex = 0xFFDC4444.toInt(),
        tintBgHex = 0xFF0A1016.toInt(),
      ),
      VisualThemePreset(
        id = "crimson",
        label = "Crimson Lore",
        paletteDesc = "dark medieval parchment textures, deep crimson shadow tones, antique gold lettering",
        recommendedVoiceId = "onyx",
        accentHex = 0xFFDA3434.toInt(),
        accentSecondaryHex = 0xFFEBC36E.toInt(),
        tintBgHex = 0xFF14080A.toInt(),
      ),
      VisualThemePreset(
        id = "sonar",
        label = "Abyssal Sonar",
        paletteDesc = "underwater abyssal teal glow, sunken ruins suspended in deep sea currents, subtle gold reflections",
        recommendedVoiceId = "blend",
        accentHex = 0xFF2DDCC8.toInt(),
        accentSecondaryHex = 0xFFF5CD5A.toInt(),
        tintBgHex = 0xFF051418.toInt(),
      ),
      VisualThemePreset(
        id = "copper",
        label = "Desert Copper",
        paletteDesc = "ancient desert canyon twilight, burnished copper lighting, weathered scroll textures",
        recommendedVoiceId = "adam",
        accentHex = 0xFFE6914B.toInt(),
        accentSecondaryHex = 0xFFFBE1AF.toInt(),
        tintBgHex = 0xFF18100A.toInt(),
      ),
    )

  val VOICE_PRESETS: List<VoicePreset> =
    listOf(
      VoicePreset(
        id = "auto",
        label = "Auto (AI Picks)",
        promptCue = "deep engaging documentary narrator timbre matched dynamically to the script and visual atmosphere",
        geminiTtsVoiceName = "Charon",
      ),
      VoicePreset(
        id = "charon",
        label = "Charon",
        promptCue = "Gemini Charon studio voice — deep, calm, authoritative, and informative narrator with crisp articulation and balanced pacing",
        geminiTtsVoiceName = "Charon",
      ),
      VoicePreset(
        id = "onyx",
        label = "Dark Onyx",
        promptCue = "low gravelly ominous mystery narrator with suspenseful pauses",
        geminiTtsVoiceName = "Algenib",
      ),
      VoicePreset(
        id = "baritone",
        label = "Warm Baritone",
        promptCue = "rich cinematic chest-resonance documentary storyteller voice",
        geminiTtsVoiceName = "Orus",
      ),
      VoicePreset(
        id = "blend",
        label = "Thriller Blend",
        promptCue = "modern investigative thriller baritone voice, crisp and gripping",
        geminiTtsVoiceName = "Umbriel",
      ),
      VoicePreset(
        id = "adam",
        label = "Punchy Mystery",
        promptCue = "fast-paced energetic high-retention mystery narrator",
        geminiTtsVoiceName = "Fenrir",
      ),
    )

  fun resolveVoicePreset(
    selectedVoice: VoicePreset,
    planRecommendedVoiceId: String?,
    themeRecommendedVoiceId: String?,
  ): VoicePreset {
    if (selectedVoice.id != "auto") return selectedVoice
    val aiPick =
      planRecommendedVoiceId
        ?.trim()
        ?.lowercase()
        ?.takeIf { it.isNotEmpty() && it != "auto" }
        ?.let { id -> VOICE_PRESETS.firstOrNull { it.id == id } }
    if (aiPick != null) return aiPick
    val themePick =
      themeRecommendedVoiceId
        ?.trim()
        ?.lowercase()
        ?.takeIf { it.isNotEmpty() && it != "auto" }
        ?.let { id -> VOICE_PRESETS.firstOrNull { it.id == id } }
    return themePick ?: VOICE_PRESETS.first { it.id == "charon" }
  }

  val QUICK_TOPIC_CHIPS: List<String> =
    listOf(
      "Antikythera Mechanism",
      "Derinkuyu Underground City",
      "Flannan Isles Mystery",
      "Codex Gigas",
      "Sunken Heracleion",
      "Emperor Qin's Tomb",
    )

  val PRESETS: List<RecipePreset> =
    listOf(
      RecipePreset(
        id = "lost-relics-mystery",
        name = "Lost Relics",
        style = "cinematic",
        defaultTopicHint = "Why Archaeologists Refuse to Open Emperor Qin's Tomb",
        promptInstruction =
          "Atmospheric ancient mystery / archaeology documentary pacing: mysterious centuries-old artifact or vanished site, astonishing modern discovery, unanswered puzzle, closing A/B theory question for comments.",
      ),
      RecipePreset(
        id = "ai-tech-digest",
        name = "AI & Tech",
        style = "educational",
        defaultTopicHint = "One new AI breakthrough explained in 15 seconds",
        promptInstruction =
          "Break down a surprising tech/AI capability in plain language: shocking first-line claim, concrete real-world example, fast payoff.",
      ),
      RecipePreset(
        id = "faceless-history",
        name = "History",
        style = "storytelling",
        defaultTopicHint = "The wild untold story behind...",
        promptInstruction =
          "Tell a dramatic historical twist with vivid visual cues, atmospheric pacing, and an unforgettable ending reveal.",
      ),
      RecipePreset(
        id = "storytime-shorts",
        name = "Storytime",
        style = "cinematic",
        defaultTopicHint = "What happens if you...",
        promptInstruction =
          "First-person or micro-narrative tension arc: sudden dilemma in beat 1, escalation in beat 2, unexpected twist in beat 3.",
      ),
      RecipePreset(
        id = "quiz-did-you-know",
        name = "Quiz / Facts",
        style = "engaging",
        defaultTopicHint = "3 mind-blowing facts you didn't know about...",
        promptInstruction =
          "Fast-paced curiosity challenge or countdown with bold 3-4 word captions and a question hook that triggers comments.",
      ),
      RecipePreset(
        id = "github-repo-explainer",
        name = "Repo / App",
        style = "educational",
        defaultTopicHint = "Open-source tool that saves hours every week",
        promptInstruction =
          "Spotlight the exact problem this tool or repo solves, highlight its killer feature clearly, and close with who should try it.",
      ),
      RecipePreset(
        id = "custom",
        name = "Custom",
        style = "engaging",
        defaultTopicHint = "",
        promptInstruction = "",
      ),
    )

  val TRANSLATION_LANGUAGES: List<Pair<String, String>> =
    listOf(
      "en" to "English",
      "bn" to "Bengali",
      "hi" to "Hindi",
      "es" to "Spanish",
      "ar" to "Arabic",
      "pt" to "Portuguese",
      "fr" to "French",
      "ja" to "Japanese",
      "ko" to "Korean",
      "id" to "Indonesian",
    )

  fun recommendedIstSlot(aspectRatio: String): String =
    if (aspectRatio == "16:9") "6:30 AM IST (Next Morning Long-Form)"
    else "5:30 AM IST (US 7:00 PM EST Peak)"

  fun auditSeoPreflight(
    title: String,
    description: String,
    hashtags: List<String>,
    hook: String,
    aspectRatio: String = "9:16",
  ): SeoAuditResult {
    val cleanTitle = title.trim()
    val cleanDesc = description.trim()
    val cleanHook = hook.trim()
    val isShort = aspectRatio != "16:9"
    val hasShortsTag =
      cleanTitle.contains("#shorts", ignoreCase = true) ||
        cleanDesc.contains("#shorts", ignoreCase = true) ||
        hashtags.any { it.equals("shorts", ignoreCase = true) }

    val checks =
      listOf(
        SeoCheckItem(
          label = "Title length (15-70 chars optimal)",
          passed = cleanTitle.length in 15..70,
          tip =
            if (cleanTitle.length < 15) "Title is very short; add curiosity or outcome."
            else if (cleanTitle.length > 70) "Keep title under 70 chars so mobile YouTube doesn't crop it."
            else "Crisp mobile title length (${cleanTitle.length} chars).",
        ),
        SeoCheckItem(
          label = if (isShort) "#Shorts discovery tag present" else "16:9 Documentary formatting",
          passed = if (isShort) hasShortsTag else cleanTitle.length >= 15,
          tip =
            if (!isShort) "Wide format skips #Shorts tag."
            else if (hasShortsTag) "#Shorts tag detected."
            else "Include #Shorts in title, description, or tags.",
        ),
        SeoCheckItem(
          label = "3+ relevant hashtags",
          passed = hashtags.size >= 3,
          tip =
            if (hashtags.size >= 3) "${hashtags.size} tags ready."
            else "Add at least 3 niche tags for feed classification.",
        ),
        SeoCheckItem(
          label = "Strong hook sentence",
          passed = cleanHook.length >= 12,
          tip =
            if (cleanHook.length >= 12) "Opening hook is defined."
            else "Generate an AI script or write a stronger 2-second hook.",
        ),
        SeoCheckItem(
          label = "Searchable description (25+ chars)",
          passed = cleanDesc.length >= 25,
          tip =
            if (cleanDesc.length >= 25) "Description adds search context."
            else "Add 1-2 sentences describing keywords viewers search for.",
        ),
      )

    val score = (checks.count { it.passed } * 100) / checks.size
    return SeoAuditResult(score = score, checks = checks)
  }

  fun formatMultiPlatformPack(video: VideoItem): String {
    val tags =
      video.hashtags.map { if (it.startsWith("#")) it else "#$it" }.joinToString(" ").ifBlank { "#Shorts" }
    val desc = video.description.ifBlank { video.topic }
    val fbCaption =
      video.facebook_caption.ifBlank {
        "${video.title.replace("#Shorts", "", ignoreCase = true).trim()} — What's your theory?\n\n$desc\n$tags #Reels"
      }
    val pinned =
      video.pinned_comment.ifBlank {
        "What do you think about ${video.topic}? A) Real historical mystery B) Unsolved legend"
      }
    val slot = video.recommended_ist_slot.ifBlank { recommendedIstSlot(video.aspect_ratio) }
    return buildString {
      appendLine("=== SCHEDULE RECOMMENDATION ===")
      appendLine(slot)
      appendLine("Reminder: Enable YouTube 'Altered or synthetic content' toggle if AI visuals/voices were used.")
      appendLine()
      appendLine("=== YOUTUBE (${video.aspect_ratio}) ===")
      appendLine("Title: ${video.title}")
      appendLine("$desc\n$tags")
      appendLine("Pinned Comment: $pinned")
      appendLine()
      appendLine("=== FACEBOOK REELS / INSTAGRAM ===")
      appendLine(fbCaption)
      appendLine()
      appendLine("=== TIKTOK ===")
      appendLine("${video.title.replace("#Shorts", "", ignoreCase = true).trim()} $tags #TikTok")
      appendLine()
      appendLine("=== X / LINKEDIN ===")
      appendLine("${video.title.replace("#Shorts", "", ignoreCase = true).trim()} — ${desc.take(180)} ${video.youtube_url ?: ""}")
    }.trim()
  }
}
