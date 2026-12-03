package com.aishorts.studio

import com.aishorts.studio.data.AppPreferences
import com.aishorts.studio.data.ChannelRecipes
import com.aishorts.studio.network.AiTextClient
import com.aishorts.studio.network.GeminiRestClient
import com.aishorts.studio.network.ScenePlan
import com.aishorts.studio.network.ScriptPlan
import com.aishorts.studio.network.UrlIngestService
import com.aishorts.studio.network.YouTubeClient
import com.aishorts.studio.util.GitHubUpdater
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
}
