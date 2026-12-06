package com.aishorts.studio

import com.aishorts.studio.data.AppPreferences
import com.aishorts.studio.data.ChannelRecipes
import com.aishorts.studio.network.AiTextClient
import com.aishorts.studio.network.GeminiRestClient
import com.aishorts.studio.network.ScenePlan
import com.aishorts.studio.network.ScriptPlan
import com.aishorts.studio.network.UrlIngestService
import com.aishorts.studio.network.YouTubeClient
import com.aishorts.studio.service.VideoRenderEngine
import com.aishorts.studio.ui.screens.LONG_DURATION_PRESETS
import com.aishorts.studio.ui.screens.cycleDurationPreset
import com.aishorts.studio.ui.screens.formatDurationLabel
import com.aishorts.studio.util.GitHubUpdater
import com.aishorts.studio.util.VideoUtil
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StandaloneStudioTests {

  @Test
  fun maskApiKeyHidesMiddleCharacters() {
    assertEquals("Not set", AppPreferences.maskApiKey(""))
    assertEquals("****", AppPreferences.maskApiKey("short"))
    assertEquals("AIza...7890", AppPreferences.maskApiKey("AIzaSyDummyKey1234567890"))
  }

  @Test
  fun buildNarratedOmniPromptIncludesScenesThemeVoiceAndRatio() {
    val plan =
      ScriptPlan(
        title = "Neutron Stars #Shorts",
        description = "Amazing facts about neutron stars.",
        hashtags = listOf("Shorts", "Space"),
        hook = "One spoon weighs as much as a mountain!",
        scenes =
          listOf(
            ScenePlan(
              narration = "Neutron stars pack a sun's mass into a city.",
              visual_prompt = "Glowing pulsar spinning in deep space",
              caption_text = "A sun inside a city",
            )
          ),
        video_prompt = "Glowing pulsar in space",
      )
    val theme = ChannelRecipes.VISUAL_THEMES.first { it.id == "sonar" }
    val voice = ChannelRecipes.VOICE_PRESETS.first { it.id == "onyx" }
    val prompt =
      GeminiRestClient.buildNarratedOmniPrompt(
        plan = plan,
        language = "en",
        durationSec = 10,
        style = "cinematic",
        aspectRatio = "16:9",
        theme = theme,
        voice = voice,
      )
    assertTrue(prompt.contains("10"))
    assertTrue(prompt.contains("16:9"))
    assertTrue(prompt.contains(theme.paletteDesc))
    assertTrue(prompt.contains(voice.promptCue))
    assertTrue(prompt.contains("Neutron stars pack a sun's mass into a city."))
  }

  @Test
  fun parseClientSecretsHandlesInstalledAndWebFormats() {
    val installed =
      """{"installed":{"client_id":"abc.apps.googleusercontent.com","client_secret":"sec123"}}"""
    val cfg1 = YouTubeClient.parseClientSecrets(installed)
    assertEquals("abc.apps.googleusercontent.com", cfg1.clientId)
    assertEquals("sec123", cfg1.clientSecret)

    val web = """{"web":{"client_id":"web-id"}}"""
    val cfg2 = YouTubeClient.parseClientSecrets(web)
    assertEquals("web-id", cfg2.clientId)
    assertNull(cfg2.clientSecret)
  }

  @Test
  fun gitHubUpdaterNormalizesRepoUrlsAndComparesVersions() {
    assertEquals("owner/my-app", GitHubUpdater.normalizeRepoSlug("owner/my-app"))
    assertEquals("owner/my-app", GitHubUpdater.normalizeRepoSlug("https://github.com/owner/my-app"))
    assertEquals("owner/my-app", GitHubUpdater.normalizeRepoSlug("https://github.com/owner/my-app.git"))
    assertEquals("owner/my-app", GitHubUpdater.normalizeRepoSlug("https://github.com/owner/my-app/releases"))
    assertNull(GitHubUpdater.normalizeRepoSlug("onlyowner"))
    assertNull(GitHubUpdater.normalizeRepoSlug("bad/repo/with spaces"))

    assertTrue(GitHubUpdater.compareVersions("v1.0.1", "1.0.0") > 0)
    assertTrue(GitHubUpdater.compareVersions("1.0.10", "1.0.2") > 0)
    assertEquals(0, GitHubUpdater.compareVersions("v1.0.0", "1.0.0"))
    assertTrue(GitHubUpdater.compareVersions("1.0.0", "v1.0.1") < 0)
    assertTrue(GitHubUpdater.compareVersions("1.2.0", "1.2.0-beta") > 0)

    assertTrue(
      GitHubUpdater.isAllowedDownloadUrl(
        "https://github.com/Rizwanami2/ai-shorts-studio/releases/download/v1.1.0/app.apk"
      )
    )
    assertTrue(
      GitHubUpdater.isAllowedDownloadUrl("https://objects.githubusercontent.com/some-release/app.apk")
    )
    assertFalse(GitHubUpdater.isAllowedDownloadUrl("http://github.com/evil/app.apk"))
    assertFalse(GitHubUpdater.isAllowedDownloadUrl("https://evil-github.com/app.apk"))

    val sampleHash = "a".repeat(64)
    assertEquals(sampleHash, GitHubUpdater.parseAssetDigest("sha256:$sampleHash"))
    assertNull(GitHubUpdater.parseAssetDigest("sha256:not-a-valid-hex"))

    val temp = java.io.File.createTempFile("apk-hash-test", ".bin")
    try {
      temp.writeText("ai-shorts-studio-safe-update-check")
      val computed = GitHubUpdater.computeFileSha256(temp)
      assertTrue(GitHubUpdater.verifySha256(temp, "sha256:$computed"))
      assertFalse(GitHubUpdater.verifySha256(temp, sampleHash))
    } finally {
      temp.delete()
    }
  }

  @Test
  fun urlIngestRejectsPrivateAndLocalUrls() {
    assertTrue(UrlIngestService.isSafePublicUrl("https://github.com/darkzOGx/youtube-automation-agent"))
    assertTrue(UrlIngestService.isSafePublicUrl("https://example.com/article"))
    assertFalse(UrlIngestService.isSafePublicUrl("http://127.0.0.1:8080/secret"))
    assertFalse(UrlIngestService.isSafePublicUrl("http://localhost:3456/api"))
    assertFalse(UrlIngestService.isSafePublicUrl("http://192.168.1.10/admin"))
    assertFalse(UrlIngestService.isSafePublicUrl("http://10.0.0.1/internal"))
    assertFalse(UrlIngestService.isSafePublicUrl("http://169.254.169.254/latest/meta-data"))
    assertFalse(UrlIngestService.isSafePublicUrl("file:///etc/passwd"))
  }

  @Test
  fun youtubeClientComputeMedianHandlesOddAndEvenCounts() {
    assertEquals(0L, YouTubeClient.computeMedian(emptyList()))
    assertEquals(300L, YouTubeClient.computeMedian(listOf(100L, 5000L, 300L)))
    assertEquals(250L, YouTubeClient.computeMedian(listOf(100L, 200L, 300L, 4000L)))
  }

  @Test
  fun visualThemesVoicesSeoAuditAndJsonExtractionWorkCleanly() {
    assertEquals(6, ChannelRecipes.VISUAL_THEMES.map { it.id }.distinct().size)
    assertTrue(ChannelRecipes.VOICE_PRESETS.any { it.id == "onyx" })
    assertTrue(ChannelRecipes.recommendedIstSlot("9:16").contains("IST"))
    assertTrue(ChannelRecipes.recommendedIstSlot("16:9").contains("IST"))

    val auditShort =
      ChannelRecipes.auditSeoPreflight(
        title = "Why Neutron Stars Break Physics #Shorts",
        description = "Discover how one spoonful outweighs Mount Everest in 15 seconds.",
        hashtags = listOf("Shorts", "Space", "Physics"),
        hook = "One spoon weighs as much as a mountain!",
        aspectRatio = "9:16",
      )
    assertEquals(100, auditShort.score)

    val auditWide =
      ChannelRecipes.auditSeoPreflight(
        title = "The Untold Mystery of Emperor Qin Tomb",
        description = "Archaeologists reveal why this ancient chamber remains sealed.",
        hashtags = listOf("History", "Mystery", "Archaeology"),
        hook = "Why has nobody opened this sealed vault for 2,200 years?",
        aspectRatio = "16:9",
      )
    assertEquals(100, auditWide.score)

    val fenced = "```json\n{\"hello\": \"world\"}\n```"
    assertEquals("{\"hello\": \"world\"}", AiTextClient.extractJsonBlock(fenced))
  }

  @Test
  fun computeChapterDurationsSplitsUpToTenMinutesWithinClipBounds() {
    assertEquals(listOf(10), GeminiRestClient.computeChapterDurations(10))
    assertEquals(listOf(15), GeminiRestClient.computeChapterDurations(15))
    assertEquals(listOf(13, 3), GeminiRestClient.computeChapterDurations(16))
    assertEquals(listOf(14, 3), GeminiRestClient.computeChapterDurations(17))
    assertEquals(listOf(15, 13, 3), GeminiRestClient.computeChapterDurations(31))
    assertEquals(listOf(15, 15, 15, 15), GeminiRestClient.computeChapterDurations(60))

    val tenMin = GeminiRestClient.computeChapterDurations(600)
    assertEquals(40, tenMin.size)
    assertEquals(600, tenMin.sum())
    assertTrue(tenMin.all { it == 15 })

    for (sec in 3..600) {
      val chapters = GeminiRestClient.computeChapterDurations(sec)
      assertEquals(sec, chapters.sum())
      assertTrue(chapters.all { it in 3..15 })
    }
  }

  @Test
  fun charonVoicePresetAndAutonomousSfxCameraDirectionsWork() {
    val autoVoice = ChannelRecipes.VOICE_PRESETS.first { it.id == "auto" }
    val charon = ChannelRecipes.VOICE_PRESETS.firstOrNull { it.id == "charon" }
    assertTrue(charon != null)
    assertEquals("Charon", charon!!.label)

    // Explicit Charon choice wins
    assertEquals("charon", ChannelRecipes.resolveVoicePreset(charon, "onyx", "adam").id)
    // Auto defers to AI-recommended voice when present
    assertEquals("charon", ChannelRecipes.resolveVoicePreset(autoVoice, "charon", "onyx").id)
    // Falls back to theme recommendation when AI omits a voice pick
    assertEquals("onyx", ChannelRecipes.resolveVoicePreset(autoVoice, "", "onyx").id)

    val plan =
      ScriptPlan(
        hook = "Hidden beneath 400 meters of basalt lies a silent vault.",
        title = "The Vault Under Basalt",
        description = "Autonomous AI investigation of a forgotten underground vault.",
        hashtags = listOf("History", "Mystery", "Shorts"),
        video_prompt = "Subterranean stone vault illuminated by warm lanterns",
        sound_design_summary = "Calm documentary authority over deep sub-bass drone and stone echoes",
        recommended_voice_id = "charon",
        scenes =
          listOf(
            ScenePlan(
              narration = "For centuries, nobody realized what the carved seal protected.",
              visual_prompt = "Ancient carved stone seal in flickering torchlight",
              caption_text = "Sealed for centuries",
              sfx_cue = "low stone rumble and crackle of wooden torch",
              music_cue = "minimalist cello pulse fading in",
              camera_motion = "slow macro push-in",
              use_image_to_video = true,
              image_prompt = "Photorealistic close-up of an ancient weathered carved basalt seal",
            ),
          ),
      )

    val prompt =
      GeminiRestClient.buildNarratedOmniPrompt(
        plan = plan,
        language = "en",
        durationSec = 10,
        style = "cinematic",
        aspectRatio = "9:16",
        theme = ChannelRecipes.VISUAL_THEMES.first { it.id == "torchlight" },
        voice = charon,
      )
    assertTrue(prompt.contains("Charon"))
    assertTrue(prompt.contains("low stone rumble and crackle of wooden torch"))
    assertTrue(prompt.contains("slow macro push-in"))
    assertTrue(prompt.contains("minimalist cello pulse fading in"))
    assertTrue(prompt.contains("deep sub-bass drone"))
  }

  @Test
  fun studioDurationPresetsLabelsCyclingAndChapterSplittingMatchSpec() {
    val expectedPresets = listOf(15, 30, 60, 120, 300, 480, 600)
    assertEquals(expectedPresets, LONG_DURATION_PRESETS)
    assertFalse(LONG_DURATION_PRESETS.contains(5))
    assertFalse(LONG_DURATION_PRESETS.contains(10))
    assertFalse(LONG_DURATION_PRESETS.contains(180))

    assertEquals(
      listOf("15s", "30s", "1m", "2m", "5m", "8m", "10m"),
      LONG_DURATION_PRESETS.map { formatDurationLabel(it) },
    )

    val visited = mutableListOf<Int>()
    var current = LONG_DURATION_PRESETS.first()
    repeat(LONG_DURATION_PRESETS.size) {
      visited.add(current)
      current = cycleDurationPreset(current)
    }
    assertEquals(expectedPresets, visited)
    assertEquals(15, current)

    assertEquals(15, cycleDurationPreset(5))
    assertEquals(15, cycleDurationPreset(10))
    assertEquals(15, cycleDurationPreset(180))
    assertEquals(15, cycleDurationPreset(-1))
    assertEquals(15, cycleDurationPreset(999))

    for (preset in expectedPresets) {
      val chapters = GeminiRestClient.computeChapterDurations(preset)
      assertTrue(chapters.isNotEmpty())
      assertEquals(preset, chapters.sum())
      assertTrue(chapters.all { it in 3..15 })
    }
  }

  @Test
  fun youtubeUploadDescriptionFormatsHashtagsCleanly() {
    val shortDesc =
      YouTubeClient.buildUploadDescription(
        description = "Beneath the waves lies a sunken marble library.",
        hashtags = listOf("History", "#Mystery", "mystery", "Ancient"),
        title = "The Sunken Library",
        isShort = true,
      )
    assertTrue(shortDesc.contains("#Shorts"))
    assertTrue(shortDesc.contains("#History"))
    assertTrue(shortDesc.contains("#Mystery"))
    assertTrue(shortDesc.contains("#Ancient"))

    val longDesc =
      YouTubeClient.buildUploadDescription(
        description = "Full 10-minute documentary exploring Antarctica's subglacial lakes. #Science",
        hashtags = listOf("science", "Documentary", "Antarctica"),
        title = "Secrets Under Antarctica",
        isShort = false,
      )
    assertFalse(longDesc.contains("#Shorts"))
    assertTrue(longDesc.contains("#Documentary"))
    assertTrue(longDesc.contains("#Antarctica"))
  }

  @Test
  fun durationScriptProfileScalesScenesAndWordBudgetsAccurately() {
    val p15 = AiTextClient.computeDurationScriptProfile(15)
    assertEquals(15, p15.durationSeconds)
    assertEquals(3, p15.sceneCount)
    assertEquals(listOf(15), p15.chapterDurations)
    assertTrue(p15.totalWordBudget in 28..38)

    val p30 = AiTextClient.computeDurationScriptProfile(30)
    assertEquals(30, p30.durationSeconds)
    assertEquals(2, p30.sceneCount)
    assertEquals(listOf(15, 15), p30.chapterDurations)
    assertEquals(p30.wordsPerScene.sum(), p30.totalWordBudget)
    assertTrue(p30.totalWordBudget in 58..72)

    val p120 = AiTextClient.computeDurationScriptProfile(120)
    assertEquals(8, p120.sceneCount)
    assertTrue(p120.totalWordBudget in 220..275)

    val p600 = AiTextClient.computeDurationScriptProfile(600)
    assertEquals(40, p600.sceneCount)
    assertEquals(600, p600.chapterDurations.sum())
    assertTrue(p600.totalWordBudget in 1200..1380)
  }

  @Test
  fun chapterTimestampsAndLockedCharonTtsHelpersWorkCleanly() {
    val scenes =
      listOf(
        ScenePlan("Narration 1", "Visual 1", "The Sealed Door"),
        ScenePlan("Narration 2", "Visual 2", "Beneath the Vault"),
        ScenePlan("Narration 3", "Visual 3", "Final Discovery"),
      )
    val ts = AiTextClient.formatChapterTimestamps(listOf(15, 15, 10), scenes)
    assertTrue(ts.contains("00:00 The Sealed Door"))
    assertTrue(ts.contains("00:15 Beneath the Vault"))
    assertTrue(ts.contains("00:30 Final Discovery"))

    val enriched = AiTextClient.appendChapterTimestampsIfNeeded("Mystery intro.", listOf(15, 15, 10), scenes)
    assertTrue(enriched.startsWith("Mystery intro."))
    assertTrue(enriched.contains("Chapters:\n00:00 The Sealed Door"))

    // Verify Gemini TTS prebuilt voice mapping
    assertEquals("Charon", ChannelRecipes.VOICE_PRESETS.first { it.id == "charon" }.geminiTtsVoiceName)

    // Verify synthetic WAV parser and PCM mixing
    val pcmCount = 4
    val wav = ByteArray(44 + pcmCount * 2)
    val bb = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
    bb.put("RIFF".toByteArray())
    bb.putInt(36 + pcmCount * 2)
    bb.put("WAVE".toByteArray())
    bb.put("fmt ".toByteArray())
    bb.putInt(16) // fmt size
    bb.putShort(1) // PCM
    bb.putShort(1) // mono
    bb.putInt(24000) // sampleRate
    bb.putInt(48000) // byteRate
    bb.putShort(2) // blockAlign
    bb.putShort(16) // bitsPerSample
    bb.put("data".toByteArray())
    bb.putInt(pcmCount * 2)
    bb.putShort(1000)
    bb.putShort(-1000)
    bb.putShort(2000)
    bb.putShort(-2000)

    val parsed = VideoUtil.parseWavBytes(wav)
    assertTrue(parsed != null)
    assertEquals(24000, parsed!!.sampleRate)
    assertEquals(1, parsed.channels)
    assertEquals(4, parsed.samples.size)

    val resampled = VideoUtil.resampleToMono(parsed.samples, 1, 24000, 44100)
    assertTrue(resampled.size >= 6)

    val mixed =
      VideoUtil.mixPcmTracks(
        voice = shortArrayOf(1000, 2000, 32700),
        bed = shortArrayOf(400, -400, 4000),
        maxSamples = 3,
        bedGain = 0.25f,
      )
    assertEquals(1100, mixed[0].toInt())
    assertEquals(1900, mixed[1].toInt())
    assertEquals(32767, mixed[2].toInt())

    // When voice exceeds maxSamples, trailing edge fades smoothly to 0
    val truncatedFade =
      VideoUtil.mixPcmTracks(
        voice = shortArrayOf(10000, 10000, 10000, 10000, 10000),
        bed = ShortArray(0),
        maxSamples = 3,
      )
    assertEquals(3, truncatedFade.size)
    assertEquals(0, truncatedFade[2].toInt())
  }

  @Test
  fun peakIstPublishAtAndRenderEstimateWorkCleanly() {
    val noonUtc = Instant.parse("2026-12-03T12:00:00Z")
    // 5:30 AM IST = 00:00 UTC -> next day when already 12:00 UTC
    assertEquals(
      "2026-12-04T00:00:00Z",
      YouTubeClient.computeNextPeakIstPublishAtIso("9:16", nowUtc = noonUtc),
    )
    // 6:30 AM IST = 01:00 UTC + dayOffset=1
    assertEquals(
      "2026-12-05T01:00:00Z",
      YouTubeClient.computeNextPeakIstPublishAtIso("16:9", nowUtc = noonUtc, dayOffset = 1),
    )

    val est = VideoRenderEngine.estimateRenderWorkload(durationSec = 600, narratedMode = true, useLockedTts = true)
    assertEquals(40, est.chapterCount)
    assertEquals(40, est.estimatedTtsCalls)
    assertEquals(40, est.maxKeyframeCalls)
    assertEquals(1, est.thumbnailCalls)
    assertTrue(est.summaryLine.contains("40 Gemini Omni clip(s)"))
  }

  @Test
  fun geminiModelAutoSwitchFallbackAndErrorDetectionWorkCleanly() {
    val customFirst = GeminiRestClient.buildFallbackOrder("gemini-3.8-flash", GeminiRestClient.TEXT_MODEL_FALLBACKS)
    assertEquals("gemini-3.8-flash", customFirst.first())
    assertEquals(customFirst.distinct().size, customFirst.size)
    assertTrue(customFirst.contains("gemini-4-hydrogen"))
    assertTrue(customFirst.contains("gemini-3.5-flash-lite"))

    val defaultOrder = GeminiRestClient.buildFallbackOrder(null, GeminiRestClient.TTS_MODEL_FALLBACKS)
    assertEquals(GeminiRestClient.TTS_MODEL_FALLBACKS, defaultOrder)

    // Switchable failures: quota, overloaded, unavailable, not found, deprecated, empty output
    assertTrue(GeminiRestClient.shouldSwitchModel(429, "Quota exceeded"))
    assertTrue(GeminiRestClient.shouldSwitchModel(404, "Model not found"))
    assertTrue(GeminiRestClient.shouldSwitchModel(503, "Service unavailable"))
    assertTrue(GeminiRestClient.shouldSwitchModel(400, "Model gemini-omni-1.1-flash is deprecated"))
    assertTrue(GeminiRestClient.shouldSwitchModel(0, "gemini-4-hydrogen returned empty response."))
    assertTrue(GeminiRestClient.shouldSwitchModel(0, "gemini-nano-banana-2.1 did not return image data."))

    // Non-switchable auth/key errors
    assertFalse(GeminiRestClient.shouldSwitchModel(401, "Unauthorized"))
    assertFalse(GeminiRestClient.shouldSwitchModel(400, "API key not valid. Please pass a valid API key."))
    assertFalse(GeminiRestClient.shouldSwitchModel(0, "Gemini API Key is empty."))

    GeminiRestClient.resetStickyModels()
    assertTrue(GeminiRestClient.getActiveModelStatus().contains(GeminiRestClient.MODEL_SCRIPT))
    assertTrue(GeminiRestClient.getActiveModelStatus().contains(GeminiRestClient.MODEL_VIDEO))
    assertTrue(GeminiRestClient.getActiveModelStatus().contains(GeminiRestClient.MODEL_IMAGE))
    assertTrue(GeminiRestClient.getActiveModelStatus().contains(GeminiRestClient.MODEL_TTS))
  }

  @Test
  fun geminiCatalogDiscoveryFenceStrippingAnd400FallbackWorkCleanly() {
    val fenced = "```json\n{\"hook\":\"Wait until the end\",\"title\":\"Amazing\"}\n```"
    assertEquals(
      "{\"hook\":\"Wait until the end\",\"title\":\"Amazing\"}",
      GeminiRestClient.stripMarkdownJsonFence(fenced),
    )

    val catalog =
      listOf(
        "models/gemini-2.5-flash",
        "models/gemini-3.8-flash",
        "models/gemini-2.5-flash-image",
        "models/text-embedding-004",
      )
    val discoveredText =
      GeminiRestClient.pickPreferredModelsFromCatalog(
        availableIds = catalog,
        preferredDefaults = GeminiRestClient.TEXT_MODEL_FALLBACKS,
      ) { id ->
        id.contains("gemini") && !id.contains("embedding") && !id.contains("image")
      }
    // Preferred 3.8-flash comes before 2.5-flash, and embedding is excluded
    assertEquals(listOf("gemini-3.8-flash", "gemini-2.5-flash"), discoveredText)

    // Switchable 400 payload/schema/billing mismatch triggers fallback
    assertTrue(GeminiRestClient.shouldSwitchModel(400, "Unknown name \"response_format\": Cannot find field"))
    assertTrue(GeminiRestClient.shouldSwitchModel(400, "Billing account required for this paid tier model"))
    // Auth error still stops immediately
    assertFalse(GeminiRestClient.shouldSwitchModel(401, "Invalid API key"))
  }

  @Test
  fun manualUploadHelpersCleanFilenameAndDetectRotatedAspectRatio() {
    assertEquals(
      "my secret vlog part 2",
      com.aishorts.studio.util.MediaHelper.cleanFilenameAsTitle("/storage/emulated/0/DCIM/my_secret-vlog_part_2.mp4"),
    )
    assertEquals("My YouTube Video", com.aishorts.studio.util.MediaHelper.cleanFilenameAsTitle("   "))

    // 1080x1920 unrotated -> vertical Short
    assertEquals("9:16", com.aishorts.studio.util.VideoUtil.detectAspectRatioLabel(1080, 1920, 0))
    // 1920x1080 unrotated -> widescreen
    assertEquals("16:9", com.aishorts.studio.util.VideoUtil.detectAspectRatioLabel(1920, 1080, 0))
    // Phone camera recorded 1920x1080 with 90-degree rotation tag -> vertical Short
    assertEquals("9:16", com.aishorts.studio.util.VideoUtil.detectAspectRatioLabel(1920, 1080, 90))
    // 1080x1920 with 270-degree rotation tag -> widescreen
    assertEquals("16:9", com.aishorts.studio.util.VideoUtil.detectAspectRatioLabel(1080, 1920, 270))
  }

  @Test
  fun customScheduleAndStaggeredMultiVideoPublishingWorkCleanly() {
    val now = Instant.parse("2026-12-03T12:00:00Z")
    val istZone = java.time.ZoneId.of("Asia/Kolkata")
    val dec5MidnightUtcMillis =
      java.time.LocalDate.of(2026, 12, 5).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()

    // Dec 5, 8:30 PM IST (20:30 +05:30) == Dec 5, 15:00:00Z
    val customIso =
      YouTubeClient.computeCustomPublishAtIso(
        selectedDateUtcMillis = dec5MidnightUtcMillis,
        hour24 = 20,
        minute = 30,
        zoneId = istZone,
        nowInstant = now,
      )
    assertEquals("2026-12-05T15:00:00Z", customIso)

    // Multi-video staggered resolution: index 0 -> 15:00Z, index 1 (+24h) -> Dec 6 15:00Z
    assertEquals(
      "2026-12-05T15:00:00Z",
      YouTubeClient.resolvePublishAtIso("custom_schedule", "9:16", customIso, index = 0, staggerHours = 24, nowUtc = now),
    )
    assertEquals(
      "2026-12-06T15:00:00Z",
      YouTubeClient.resolvePublishAtIso("custom_schedule", "9:16", customIso, index = 1, staggerHours = 24, nowUtc = now),
    )
    // Peak IST staggered +3h apart: index 0 -> 2026-12-04T00:00:00Z, index 1 -> +3h = 03:00Z
    assertEquals(
      "2026-12-04T03:00:00Z",
      YouTubeClient.resolvePublishAtIso("scheduled", "9:16", null, index = 1, staggerHours = 3, nowUtc = now),
    )
    // Friendly label formatting
    val label = YouTubeClient.formatLocalScheduleLabel(customIso, istZone)
    assertTrue(label.contains("Dec 5") && label.contains("8:30"))
  }

  @Test
  fun metaSocialCaptionAndScheduledTimestampWorkCleanly() {
    val caption =
      com.aishorts.studio.network.MetaSocialClient.buildSocialCaption(
        title = "Hidden Pyramid Chamber",
        description = "Watch until the final 5 seconds.",
        hashtags = listOf("#Reels", "Mystery", "reels", "Ancient History"),
      )
    assertTrue(caption.contains("Hidden Pyramid Chamber"))
    assertTrue(caption.contains("#Reels #Mystery #AncientHistory"))

    val now = Instant.parse("2026-12-03T12:00:00Z")
    // Timestamp already >= 10m in future preserves exact epoch seconds
    val futureEpoch =
      com.aishorts.studio.network.MetaSocialClient.computeFacebookScheduledUnixSeconds(
        "2026-12-04T00:00:00Z",
        nowInstant = now,
      )
    assertEquals(Instant.parse("2026-12-04T00:00:00Z").epochSecond, futureEpoch)

    // Near-immediate timestamp is clamped to >= now + 10m per Meta Graph API rule
    val clampedEpoch =
      com.aishorts.studio.network.MetaSocialClient.computeFacebookScheduledUnixSeconds(
        "2026-12-03T12:02:00Z",
        nowInstant = now,
      )
    assertEquals(now.plusSeconds(600L).epochSecond, clampedEpoch)

    val pagesJson =
      """
      {
        "data": [
          {
            "id": "101010101",
            "name": "Mystery Vault Official",
            "access_token": "PAGE_TOK_1",
            "instagram_business_account": {
              "id": "17841400999",
              "username": "mysteryvault.ig"
            }
          },
          {
            "id": "202020202",
            "name": "Tech Pulse",
            "access_token": "PAGE_TOK_2"
          }
        ]
      }
      """.trimIndent()
    val discovered = com.aishorts.studio.network.MetaSocialClient.parseDiscoveredPagesJson(pagesJson)
    assertEquals(2, discovered.size)
    assertEquals("101010101", discovered[0].pageId)
    assertEquals("Mystery Vault Official", discovered[0].pageName)
    assertEquals("PAGE_TOK_1", discovered[0].pageAccessToken)
    assertEquals("17841400999", discovered[0].igUserId)
    assertEquals("mysteryvault.ig", discovered[0].igUsername)
    assertEquals("202020202", discovered[1].pageId)
    assertEquals(null, discovered[1].igUserId)
  }
}
