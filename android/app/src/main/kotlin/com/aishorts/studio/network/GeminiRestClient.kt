package com.aishorts.studio.network

import android.util.Base64
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

internal class GeminiApiException(
  val httpCode: Int,
  message: String,
) : RuntimeException(message)

class GeminiRestClient {

  private val gson = Gson()
  private val jsonMedia = "application/json; charset=utf-8".toMediaType()
  private val client =
    OkHttpClient.Builder()
      .connectTimeout(30, TimeUnit.SECONDS)
      .readTimeout(600, TimeUnit.SECONDS)
      .writeTimeout(180, TimeUnit.SECONDS)
      .build()

  companion object {
    const val MODEL_SCRIPT = "gemini-4-hydrogen"
    const val MODEL_VIDEO = "gemini-omni-1.2-flash"
    const val MODEL_IMAGE = "gemini-nano-banana-2.1"
    const val MODEL_TTS = "gemini-3.8-flash-tts"
    const val MAX_SINGLE_CLIP_SECONDS = 15
    const val MAX_LONG_VIDEO_SECONDS = 600

    val TEXT_MODEL_FALLBACKS =
      listOf(
        "gemini-4-hydrogen",
        "gemini-4-neon",
        "gemini-3.8-flash",
        "gemini-3.6-flash",
        "gemini-3.5-flash-lite",
        "gemini-4-argon",
        "gemini-flash-latest",
        "gemini-2.5-flash",
        "gemini-2.5-pro",
      )

    val VIDEO_MODEL_FALLBACKS =
      listOf(
        "gemini-omni-1.2-flash",
        "gemini-omni-1.1-flash",
      )

    val IMAGE_MODEL_FALLBACKS =
      listOf(
        "gemini-nano-banana-2.1",
        "gemini-3.1-flash-image",
        "gemini-3.1-flash-lite-image",
        "gemini-3-pro-image",
        "gemini-2.5-flash-image",
      )

    val TTS_MODEL_FALLBACKS =
      listOf(
        "gemini-3.8-flash-tts",
        "gemini-3.8-flash-lite-tts",
        "gemini-3.1-flash-tts-preview",
        "gemini-2.5-flash-preview-tts",
      )

    private const val TRANSPORT_AUTO = "Auto"
    private const val TRANSPORT_INTERACTIONS = "Interactions"
    private const val TRANSPORT_GENERATE_CONTENT = "generateContent"

    @Volatile var activeScriptModel: String = MODEL_SCRIPT
      private set
    @Volatile var activeVideoModel: String = MODEL_VIDEO
      private set
    @Volatile var activeImageModel: String = MODEL_IMAGE
      private set
    @Volatile var activeTtsModel: String = MODEL_TTS
      private set
    @Volatile var activeScriptTransport: String = TRANSPORT_AUTO
      private set
    @Volatile var activeImageTransport: String = TRANSPORT_AUTO
      private set
    @Volatile private var activeScriptEndpoint: String = API_V1BETA
    @Volatile private var activeVideoEndpoint: String = API_V1BETA
    @Volatile private var activeImageEndpoint: String = API_V1BETA
    @Volatile private var activeTtsEndpoint: String = API_V1BETA
    @Volatile private var discoveredTextModels: List<String> = emptyList()
    @Volatile private var discoveredVideoModels: List<String> = emptyList()
    @Volatile private var discoveredImageModels: List<String> = emptyList()
    @Volatile private var discoveredTtsModels: List<String> = emptyList()

    private const val API_V1 = "https://generativelanguage.googleapis.com/v1"
    private const val API_V1BETA = "https://generativelanguage.googleapis.com/v1beta"
    private const val UPLOAD_V1BETA = "https://generativelanguage.googleapis.com/upload/v1beta/files"
    private const val REVISION_HEADER = "2026-05-20"

    fun buildFallbackOrder(preferredModel: String?, defaults: List<String>): List<String> {
      val ordered = LinkedHashSet<String>()
      val cleanPreferred = preferredModel?.trim()?.takeIf { it.isNotEmpty() }
      if (cleanPreferred != null) {
        ordered.add(cleanPreferred)
      }
      defaults.forEach { m ->
        val clean = m.trim()
        if (clean.isNotEmpty()) ordered.add(clean)
      }
      return ordered.toList()
    }

    fun shouldSwitchModel(httpCode: Int, message: String?): Boolean {
      val lower = message.orEmpty().lowercase()
      if (httpCode == 401 ||
        lower.contains("api key not valid") ||
        lower.contains("api_key_invalid") ||
        lower.contains("api key is empty")
      ) {
        return false
      }
      if (httpCode in setOf(403, 404, 408, 429, 500, 502, 503, 504)) {
        return true
      }
      if (httpCode == 400 && (
          lower.contains("model") ||
            lower.contains("not found") ||
            lower.contains("not supported") ||
            lower.contains("unsupported") ||
            lower.contains("deprecated") ||
            lower.contains("shut down") ||
            lower.contains("unknown name") ||
            lower.contains("invalid") ||
            lower.contains("schema") ||
            lower.contains("revision") ||
            lower.contains("permission") ||
            lower.contains("billing") ||
            lower.contains("paid") ||
            lower.contains("tier") ||
            lower.contains("feature")
          )
      ) {
        return true
      }
      return lower.contains("quota") ||
        lower.contains("rate limit") ||
        lower.contains("resource exhausted") ||
        lower.contains("overloaded") ||
        lower.contains("unavailable") ||
        lower.contains("not found") ||
        lower.contains("not supported") ||
        lower.contains("unsupported") ||
        lower.contains("deprecated") ||
        lower.contains("shut down") ||
        lower.contains("does not exist") ||
        lower.contains("billing") ||
        lower.contains("paid") ||
        lower.contains("timed out") ||
        lower.contains("timeout") ||
        lower.contains("empty response") ||
        lower.contains("empty script") ||
        lower.contains("did not return")
    }

    fun stripMarkdownJsonFence(raw: String): String {
      var cleaned = raw.trim()
      if (cleaned.startsWith("```")) {
        cleaned = cleaned.removePrefix("```json").removePrefix("```JSON").removePrefix("```").trimStart('\r', '\n', ' ')
        if (cleaned.endsWith("```")) {
          cleaned = cleaned.removeSuffix("```")
        }
      }
      return cleaned.trim()
    }

    fun pickPreferredModelsFromCatalog(
      availableIds: List<String>,
      preferredDefaults: List<String>,
      fallbackPredicate: (String) -> Boolean,
    ): List<String> {
      val cleanAvailable =
        availableIds
          .map { it.removePrefix("models/").trim() }
          .filter { it.isNotEmpty() }
          .distinct()
      if (cleanAvailable.isEmpty()) return preferredDefaults
      val availableSet = cleanAvailable.toSet()
      val ordered = LinkedHashSet<String>()
      preferredDefaults.forEach { preferred ->
        if (availableSet.contains(preferred)) {
          ordered.add(preferred)
        }
      }
      cleanAvailable.forEach { id ->
        if (!ordered.contains(id) && fallbackPredicate(id.lowercase())) {
          ordered.add(id)
        }
      }
      return ordered.toList()
    }

    fun getActiveModelStatus(): String {
      val scriptSuffix =
        if (activeScriptTransport != TRANSPORT_AUTO) " ($activeScriptTransport)" else ""
      return "Script: $activeScriptModel$scriptSuffix • Video: $activeVideoModel • Image: $activeImageModel • TTS: $activeTtsModel"
    }

    fun resetStickyModels() {
      activeScriptModel = MODEL_SCRIPT
      activeVideoModel = MODEL_VIDEO
      activeImageModel = MODEL_IMAGE
      activeTtsModel = MODEL_TTS
      activeScriptTransport = TRANSPORT_AUTO
      activeImageTransport = TRANSPORT_AUTO
      activeScriptEndpoint = API_V1BETA
      activeVideoEndpoint = API_V1BETA
      activeImageEndpoint = API_V1BETA
      activeTtsEndpoint = API_V1BETA
      discoveredTextModels = emptyList()
      discoveredVideoModels = emptyList()
      discoveredImageModels = emptyList()
      discoveredTtsModels = emptyList()
    }

    /**
     * Splits any total duration (3..600s) into sequential cloud clips each within Gemini Omni's
     * single-generation 3..15s window, adjusting the penultimate clip if the tail is 1..2s.
     */
    fun computeChapterDurations(totalSeconds: Int): List<Int> {
      val clamped = totalSeconds.coerceIn(3, MAX_LONG_VIDEO_SECONDS)
      if (clamped <= MAX_SINGLE_CLIP_SECONDS) return listOf(clamped)
      val fullChapters = clamped / MAX_SINGLE_CLIP_SECONDS
      val remainder = clamped % MAX_SINGLE_CLIP_SECONDS
      return when (remainder) {
        0 -> List(fullChapters) { MAX_SINGLE_CLIP_SECONDS }
        1, 2 ->
          List(fullChapters - 1) { MAX_SINGLE_CLIP_SECONDS } +
            listOf(MAX_SINGLE_CLIP_SECONDS - (3 - remainder), 3)
        else -> List(fullChapters) { MAX_SINGLE_CLIP_SECONDS } + listOf(remainder)
      }
    }

    fun buildNarratedOmniPrompt(
      plan: ScriptPlan,
      language: String,
      durationSec: Int,
      style: String = "engaging",
      aspectRatio: String = "9:16",
      theme: VisualThemePreset? = null,
      voice: VoicePreset? = null,
      suppressSpokenDialogue: Boolean = false,
    ): String {
      val scenes = plan.scenes
      val formatDesc =
        if (aspectRatio == "16:9") "16:9 widescreen cinematic documentary video"
        else "vertical 9:16 YouTube Short & Reel"
      val themeCue = theme?.let { "Visual palette: ${it.paletteDesc}." }.orEmpty()
      val voiceCue =
        if (suppressSpokenDialogue) {
          "No spoken dialogue or voiceover; generate purely cinematic visuals, crisp environmental SFX, and ambient underscore."
        } else {
          voice?.let { "Narrator voice: ${it.promptCue}." }.orEmpty()
        }
      val soundDesignCue =
        plan.sound_design_summary.trim().takeIf { it.isNotEmpty() }?.let { "Sound design: $it." }.orEmpty()
      val safetyCue =
        if (suppressSpokenDialogue) {
          "Place clean short captions inside safe screen zones, keep zero external source watermarks, and mix SFX and dark ambient music cleanly with no dialogue."
        } else {
          "Place clean short captions inside safe screen zones, keep zero external source watermarks, and mix clear studio narration cleanly over crisp timed SFX and an atmospheric underscore."
        }

      if (scenes.isEmpty()) {
        return listOf(
          "$formatDesc ($style).",
          plan.video_prompt.trim(),
          themeCue,
          voiceCue,
          soundDesignCue,
          safetyCue,
        ).filter { it.isNotBlank() }.joinToString(" ")
      }
      val step = maxOf(1, durationSec / scenes.size)
      val timeline =
        scenes.mapIndexed { idx, scene ->
          val start = idx * step
          val end = if (idx == scenes.lastIndex) durationSec else (idx + 1) * step
          val parts =
            mutableListOf(
              "[${start}-${end}s] Visual: ${scene.visual_prompt}.",
            )
          scene.camera_motion.trim().takeIf { it.isNotEmpty() }?.let {
            parts.add("Camera motion: $it.")
          }
          if (!suppressSpokenDialogue) {
            parts.add("Spoken narration ($language): \"${scene.narration}\".")
          }
          scene.sfx_cue.trim().takeIf { it.isNotEmpty() }?.let {
            parts.add("Sound design / SFX: $it.")
          }
          scene.music_cue.trim().takeIf { it.isNotEmpty() }?.let {
            parts.add("Music cue: $it.")
          }
          parts.add("Caption: \"${scene.caption_text}\".")
          parts.joinToString(" ")
        }.joinToString(" ")
      return listOf(
        if (suppressSpokenDialogue) "Create a $durationSec-second $formatDesc ($style style, no spoken dialogue)."
        else "Create a $durationSec-second $formatDesc ($style style, spoken language: $language).",
        themeCue,
        voiceCue,
        soundDesignCue,
        if (suppressSpokenDialogue) "" else "Opening hook: \"${plan.hook}\".",
        timeline,
        safetyCue,
      ).filter { it.isNotBlank() }.joinToString(" ")
    }

    internal fun extractContentFromInteraction(
      json: JSONObject,
      expectedType: String,
    ): JSONObject? {
      val steps = json.optJSONArray("steps")
      if (steps != null) {
        for (i in steps.length() - 1 downTo 0) {
          val step = steps.optJSONObject(i) ?: continue
          if (step.optString("type") != "model_output") continue
          val content = step.optJSONArray("content") ?: continue
          for (j in 0 until content.length()) {
            val part = content.optJSONObject(j) ?: continue
            if (part.optString("type") == expectedType) {
              return part
            }
          }
        }
      }
      val outputs = json.optJSONArray("outputs")
      if (outputs != null) {
        for (i in outputs.length() - 1 downTo 0) {
          val part = outputs.optJSONObject(i) ?: continue
          if (part.optString("type") == expectedType) {
            return part
          }
        }
      }
      return json.optJSONObject("output_$expectedType")
    }

    internal fun extractTextFromInteraction(json: JSONObject): String? {
      val sb = StringBuilder()
      val steps = json.optJSONArray("steps")
      if (steps != null) {
        for (i in 0 until steps.length()) {
          val step = steps.optJSONObject(i) ?: continue
          if (step.optString("type") != "model_output") continue
          val content = step.optJSONArray("content") ?: continue
          for (j in 0 until content.length()) {
            val part = content.optJSONObject(j) ?: continue
            if (part.optString("type") == "text") {
              sb.append(part.optString("text"))
            }
          }
        }
      }
      if (sb.isNotBlank()) return sb.toString()

      val outputs = json.optJSONArray("outputs")
      if (outputs != null) {
        for (i in 0 until outputs.length()) {
          val part = outputs.optJSONObject(i) ?: continue
          if (part.optString("type") == "text") {
            sb.append(part.optString("text"))
          }
        }
      }
      if (sb.isNotBlank()) return sb.toString()

      val topText = json.optString("output_text")
      if (topText.isNotBlank()) return topText
      val topObj = json.optJSONObject("output_text")
      return topObj?.optString("text")?.takeIf { it.isNotBlank() }
    }
  }

  suspend fun testApiKey(apiKey: String): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "API key is empty." }
        val req =
          Request.Builder()
            .url("$API_V1BETA/models?pageSize=100")
            .header("x-goog-api-key", cleanKey)
            .get()
            .build()
        val catalogIds =
          client.newCall(req).execute().use { resp ->
            val bodyStr = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
              error(parseApiError(bodyStr, resp.code))
            }
            val arr = JSONObject(bodyStr).optJSONArray("models")
            buildList {
              if (arr != null) {
                for (i in 0 until arr.length()) {
                  val name = arr.optJSONObject(i)?.optString("name").orEmpty()
                  val short = name.removePrefix("models/").trim()
                  if (short.isNotEmpty()) add(short)
                }
              }
            }
          }

        val textCandidates =
          pickPreferredModelsFromCatalog(catalogIds, TEXT_MODEL_FALLBACKS) { id ->
            id.contains("gemini") &&
              !id.contains("embedding") &&
              !id.contains("tts") &&
              !id.contains("omni") &&
              !id.contains("image") &&
              !id.contains("aqa")
          }
        val videoCandidates =
          pickPreferredModelsFromCatalog(catalogIds, VIDEO_MODEL_FALLBACKS) { id ->
            id.contains("omni")
          }
        val imageCandidates =
          pickPreferredModelsFromCatalog(catalogIds, IMAGE_MODEL_FALLBACKS) { id ->
            id.contains("image") || id.contains("banana")
          }
        val ttsCandidates =
          pickPreferredModelsFromCatalog(catalogIds, TTS_MODEL_FALLBACKS) { id ->
            id.contains("tts")
          }

        discoveredTextModels = textCandidates
        discoveredVideoModels = videoCandidates
        discoveredImageModels = imageCandidates
        discoveredTtsModels = ttsCandidates

        activeScriptTransport = TRANSPORT_AUTO
        activeImageTransport = TRANSPORT_AUTO
        if (textCandidates.isNotEmpty()) activeScriptModel = textCandidates.first()
        if (videoCandidates.isNotEmpty()) activeVideoModel = videoCandidates.first()
        if (imageCandidates.isNotEmpty()) activeImageModel = imageCandidates.first()
        if (ttsCandidates.isNotEmpty()) activeTtsModel = ttsCandidates.first()

        // Run a lightweight live generation probe so Verify proves real generation works
        executeJsonWithFallback(
          apiKey = cleanKey,
          prompt = "Reply ONLY with JSON: {\"ok\":true}",
          schema = null,
          preferredModel = activeScriptModel,
          updateSticky = true,
        )

        val videoSummary =
          if (videoCandidates.isNotEmpty()) videoCandidates.first()
          else "Not listed on key (check Paid Tier / Billing)"
        val imageSummary = imageCandidates.firstOrNull() ?: activeImageModel
        val ttsSummary = ttsCandidates.firstOrNull() ?: activeTtsModel
        "Text OK ($activeScriptModel via $activeScriptTransport) • Video: $videoSummary • Image: $imageSummary • TTS: $ttsSummary"
      }
    }

  suspend fun generateScriptPlan(
    apiKey: String,
    topic: String,
    language: String,
    style: String = "engaging",
    sceneCount: Int = 3,
  ): ScriptPlan =
    withContext(Dispatchers.IO) {
      val schema =
        JSONObject().apply {
          put("type", "object")
          put(
            "properties",
            JSONObject().apply {
              put("hook", JSONObject().put("type", "string"))
              put("title", JSONObject().put("type", "string"))
              put("description", JSONObject().put("type", "string"))
              put(
                "hashtags",
                JSONObject()
                  .put("type", "array")
                  .put("items", JSONObject().put("type", "string")),
              )
              put("video_prompt", JSONObject().put("type", "string"))
              put(
                "scenes",
                JSONObject()
                  .put("type", "array")
                  .put(
                    "items",
                    JSONObject().apply {
                      put("type", "object")
                      put(
                        "properties",
                        JSONObject().apply {
                          put("narration", JSONObject().put("type", "string"))
                          put("visual_prompt", JSONObject().put("type", "string"))
                          put("caption_text", JSONObject().put("type", "string"))
                        },
                      )
                      put("required", JSONArray(listOf("narration", "visual_prompt", "caption_text")))
                    },
                  ),
              )
            },
          )
          put(
            "required",
            JSONArray(listOf("hook", "title", "description", "hashtags", "video_prompt", "scenes")),
          )
        }

      val prompt =
        """
        Create a high-retention vertical YouTube Shorts plan about: $topic
        Language: $language
        Tone/Style: $style
        Number of scenes: $sceneCount
        Rules:
        - Each scene narration must be 1 short punchy spoken sentence (~3-4 seconds).
        - Keep title catchy and under 65 characters.
        - Include Shorts in hashtags.
        - Write vivid vertical 9:16 visual_prompt descriptions.
        - Keep caption_text to max 6 words per scene.
        """.trimIndent()

      val rawJson =
        executeJsonWithFallback(
          apiKey = apiKey,
          prompt = prompt,
          schema = schema,
          preferredModel = activeScriptModel,
          updateSticky = true,
        )
      gson.fromJson(stripMarkdownJsonFence(rawJson), ScriptPlan::class.java)
    }

  suspend fun generateJsonText(
    apiKey: String,
    prompt: String,
    schema: JSONObject? = null,
    model: String = MODEL_SCRIPT,
  ): String =
    withContext(Dispatchers.IO) {
      val preferred = if (model == MODEL_SCRIPT) activeScriptModel else model
      executeJsonWithFallback(
        apiKey = apiKey,
        prompt = prompt,
        schema = schema,
        preferredModel = preferred,
        updateSticky = (model == MODEL_SCRIPT),
      )
    }

  private suspend fun executeJsonWithFallback(
    apiKey: String,
    prompt: String,
    schema: JSONObject?,
    preferredModel: String,
    updateSticky: Boolean,
  ): String {
    val candidates = buildFallbackOrder(preferredModel, discoveredTextModels + TEXT_MODEL_FALLBACKS)
    val shouldTryInteractionsFirst =
      !updateSticky || activeScriptTransport != TRANSPORT_GENERATE_CONTENT

    var interactionsError: Exception? = null
    if (shouldTryInteractionsFirst) {
      try {
        val result =
          runWithModelFallback(
            preferredModel = preferredModel,
            defaults = candidates,
            endpoints = listOf(activeScriptEndpoint, API_V1BETA, API_V1),
            onSelected = { selectedModel, endpoint ->
              if (updateSticky) {
                activeScriptModel = selectedModel
                activeScriptEndpoint = endpoint
                activeScriptTransport = TRANSPORT_INTERACTIONS
              }
            },
          ) { selectedModel, endpoint ->
            val payload =
              JSONObject().apply {
                put("model", selectedModel)
                put("input", prompt)
                put(
                  "response_format",
                  JSONObject().apply {
                    put("type", "text")
                    put("mime_type", "application/json")
                    if (schema != null) {
                      put("schema", schema)
                    }
                  },
                )
              }
            val interaction = createAndAwaitInteraction(apiKey, payload, endpointBase = endpoint)
            val text =
              extractTextFromInteraction(interaction)
                ?: error("$selectedModel returned empty response.")
            stripMarkdownJsonFence(text)
          }
        return result
      } catch (ce: CancellationException) {
        throw ce
      } catch (ex: Exception) {
        if (!shouldSwitchModel((ex as? GeminiApiException)?.httpCode ?: 0, ex.message)) {
          throw ex
        }
        interactionsError = ex
      }
    }

    return try {
      runWithModelFallback(
        preferredModel = preferredModel,
        defaults = candidates,
        endpoints = listOf(API_V1BETA),
        onSelected = { selectedModel, endpoint ->
          if (updateSticky) {
            activeScriptModel = selectedModel
            activeScriptEndpoint = endpoint
            activeScriptTransport = TRANSPORT_GENERATE_CONTENT
          }
        },
      ) { selectedModel, endpoint ->
        val raw = generateContentJson(apiKey, selectedModel, prompt, schema, endpoint)
        stripMarkdownJsonFence(raw)
      }
    } catch (ce: CancellationException) {
      throw ce
    } catch (gcEx: Exception) {
      val baseMsg =
        if (interactionsError != null) {
          "Interactions (${interactionsError.message}) & generateContent (${gcEx.message})"
        } else {
          gcEx.message ?: "Gemini text generation failed"
        }
      throw IllegalStateException("Gemini script/JSON failed: $baseMsg", gcEx)
    }
  }

  private fun generateContentJson(
    apiKey: String,
    model: String,
    prompt: String,
    schema: JSONObject?,
    endpointBase: String = API_V1BETA,
  ): String {
    val cleanKey = apiKey.trim()
    require(cleanKey.isNotEmpty()) { "Gemini API Key is not set. Add it in Settings." }

    fun send(includeSchema: Boolean): String {
      val genConfig =
        JSONObject().apply {
          put("responseMimeType", "application/json")
          if (includeSchema && schema != null) {
            put("responseSchema", schema)
          }
        }
      val payload =
        JSONObject().apply {
          put(
            "contents",
            JSONArray().put(
              JSONObject()
                .put("role", "user")
                .put("parts", JSONArray().put(JSONObject().put("text", prompt))),
            ),
          )
          put("generationConfig", genConfig)
        }
      val req =
        Request.Builder()
          .url("$endpointBase/models/$model:generateContent")
          .header("x-goog-api-key", cleanKey)
          .post(payload.toString().toRequestBody(jsonMedia))
          .build()
      client.newCall(req).execute().use { resp ->
        val raw = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          throw GeminiApiException(resp.code, parseApiError(raw, resp.code))
        }
        val candidates = JSONObject(raw).optJSONArray("candidates")
        val parts = candidates?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
        val sb = StringBuilder()
        if (parts != null) {
          for (i in 0 until parts.length()) {
            val t = parts.optJSONObject(i)?.optString("text").orEmpty()
            if (t.isNotEmpty()) sb.append(t)
          }
        }
        return sb.toString().takeIf { it.isNotBlank() }
          ?: error("$model returned empty response.")
      }
    }

    return try {
      send(includeSchema = schema != null)
    } catch (ex: GeminiApiException) {
      if (schema != null && ex.httpCode == 400) {
        send(includeSchema = false)
      } else {
        throw ex
      }
    }
  }

  suspend fun generateOmniVideo(
    apiKey: String,
    topic: String,
    prompt: String?,
    language: String,
    durationSec: Int,
    resolution: String,
    aspectRatio: String = "9:16",
    startImageBase64: String? = null,
    endImageBase64: String? = null,
    startImageMimeType: String = "image/jpeg",
  ): Pair<ByteArray, String?> =
    withContext(Dispatchers.IO) {
      val cleanRatio = if (aspectRatio == "16:9") "16:9" else "9:16"
      val basePrompt =
        prompt?.trim().takeIf { !it.isNullOrEmpty() }
          ?: "Create an engaging $cleanRatio video about: $topic. Language: $language. " +
            "Use cinematic framing, clean visuals with zero watermarks, and fitting audio."

      val cleanStart = startImageBase64?.substringAfter("base64,", startImageBase64)?.trim()
      val cleanEnd = endImageBase64?.substringAfter("base64,", endImageBase64)?.trim()

      runWithModelFallback(
        preferredModel = activeVideoModel,
        defaults = discoveredVideoModels + VIDEO_MODEL_FALLBACKS,
        endpoints = listOf(activeVideoEndpoint, API_V1BETA, API_V1),
        onSelected = { selectedModel, endpoint ->
          activeVideoModel = selectedModel
          activeVideoEndpoint = endpoint
        },
      ) { selectedModel, endpoint ->
        val payload =
          JSONObject().apply {
            put("model", selectedModel)
            if (!cleanStart.isNullOrEmpty() && !cleanEnd.isNullOrEmpty()) {
              require(durationSec <= 10) { "Two-frame transitions support 3s to 10s duration." }
              val text =
                "$basePrompt. Use the first image as the starting frame and the second image as the final frame."
              put(
                "input",
                JSONArray().apply {
                  put(imagePart(cleanStart, startImageMimeType))
                  put(imagePart(cleanEnd))
                  put(JSONObject().put("type", "text").put("text", text))
                },
              )
            } else if (!cleanStart.isNullOrEmpty()) {
              val text =
                if (basePrompt.contains("starting frame", ignoreCase = true) ||
                  basePrompt.contains("first frame", ignoreCase = true) ||
                  basePrompt.contains("reference keyframe", ignoreCase = true)
                ) {
                  basePrompt
                } else {
                  "$basePrompt. Use this image as the starting reference keyframe and bring it to life cleanly with matching motion, lighting continuity, and synced audio."
                }
              put(
                "input",
                JSONArray().apply {
                  put(imagePart(cleanStart, startImageMimeType))
                  put(JSONObject().put("type", "text").put("text", text))
                },
              )
            } else {
              put("input", basePrompt)
            }

            put(
              "response_format",
              JSONObject().apply {
                put("type", "video")
                put("aspect_ratio", cleanRatio)
                put("duration", "${durationSec}s")
                put("resolution", resolution)
              },
            )
          }

        val interaction = createAndAwaitInteraction(apiKey, payload, endpointBase = endpoint)
        val part =
          extractContentFromInteraction(interaction, "video")
            ?: error("$selectedModel did not return video data.")
        val bytes = resolveMediaBytes(apiKey, part)
        val interactionId = interaction.optString("id").takeIf { it.isNotBlank() }
        bytes to interactionId
      }
    }

  suspend fun extendOmniVideo(
    apiKey: String,
    sourceFile: File,
    previousInteractionId: String?,
    prompt: String,
    durationSec: Int,
    resolution: String,
    aspectRatio: String = "9:16",
  ): Pair<ByteArray, String?> =
    withContext(Dispatchers.IO) {
      val cleanPrompt =
        if (prompt.contains("extend", ignoreCase = true) ||
          prompt.contains("continue", ignoreCase = true)
        ) {
          prompt.trim()
        } else {
          "Extend this video. ${prompt.trim()}"
        }
      val uploadedUri =
        if (previousInteractionId.isNullOrBlank()) uploadVideoAndWait(apiKey, sourceFile) else null

      runWithModelFallback(
        preferredModel = activeVideoModel,
        defaults = discoveredVideoModels + VIDEO_MODEL_FALLBACKS,
        endpoints = listOf(activeVideoEndpoint, API_V1BETA, API_V1),
        onSelected = { selectedModel, endpoint ->
          activeVideoModel = selectedModel
          activeVideoEndpoint = endpoint
        },
      ) { selectedModel, endpoint ->
        val payload =
          JSONObject().apply {
            put("model", selectedModel)
            if (!previousInteractionId.isNullOrBlank()) {
              put("previous_interaction_id", previousInteractionId)
              put("input", cleanPrompt)
            } else {
              put(
                "input",
                JSONArray().apply {
                  put(
                    JSONObject()
                      .put("type", "video")
                      .put("uri", uploadedUri)
                      .put("mime_type", "video/mp4")
                  )
                  put(JSONObject().put("type", "text").put("text", cleanPrompt))
                },
              )
            }
            put(
              "response_format",
              JSONObject().apply {
                put("type", "video")
                put("aspect_ratio", if (aspectRatio == "16:9") "16:9" else "9:16")
                put("duration", "${durationSec}s")
                put("resolution", resolution)
              },
            )
          }

        val interaction = createAndAwaitInteraction(apiKey, payload, endpointBase = endpoint)
        val part =
          extractContentFromInteraction(interaction, "video")
            ?: error("$selectedModel extension returned no video data.")
        val bytes = resolveMediaBytes(apiKey, part)
        val newId = interaction.optString("id").takeIf { it.isNotBlank() }
        bytes to newId
      }
    }

  suspend fun generateKeyframeImage(
    apiKey: String,
    prompt: String,
    aspectRatio: String = "9:16",
  ): Pair<ByteArray, String> =
    withContext(Dispatchers.IO) {
      val cleanRatio = if (aspectRatio == "16:9") "16:9" else "9:16"
      val fullPrompt =
        "${prompt.trim()}. Ultra-clean photorealistic cinematic frame, zero text overlays, zero watermarks."
      val candidates = buildFallbackOrder(activeImageModel, discoveredImageModels + IMAGE_MODEL_FALLBACKS)
      if (activeImageTransport != TRANSPORT_GENERATE_CONTENT) {
        try {
          return@withContext runWithModelFallback(
            preferredModel = activeImageModel,
            defaults = candidates,
            endpoints = listOf(activeImageEndpoint, API_V1BETA, API_V1),
            onSelected = { selectedModel, endpoint ->
              activeImageModel = selectedModel
              activeImageEndpoint = endpoint
              activeImageTransport = TRANSPORT_INTERACTIONS
            },
          ) { selectedModel, endpoint ->
            val payload =
              JSONObject().apply {
                put("model", selectedModel)
                put("input", fullPrompt)
                put(
                  "response_format",
                  JSONObject().apply {
                    put("type", "image")
                    put("aspect_ratio", cleanRatio)
                    put("image_size", "1K")
                  },
                )
              }

            val interaction = createAndAwaitInteraction(apiKey, payload, endpointBase = endpoint)
            val part =
              extractContentFromInteraction(interaction, "image")
                ?: error("$selectedModel did not return image data.")
            val bytes = resolveMediaBytes(apiKey, part)
            val mimeType = part.optString("mime_type").ifBlank { "image/png" }
            bytes to mimeType
          }
        } catch (ce: CancellationException) {
          throw ce
        } catch (ex: Exception) {
          if (!shouldSwitchModel((ex as? GeminiApiException)?.httpCode ?: 0, ex.message)) {
            throw ex
          }
        }
      }

      runWithModelFallback(
        preferredModel = activeImageModel,
        defaults = candidates,
        endpoints = listOf(API_V1BETA),
        onSelected = { selectedModel, endpoint ->
          activeImageModel = selectedModel
          activeImageEndpoint = endpoint
          activeImageTransport = TRANSPORT_GENERATE_CONTENT
        },
      ) { selectedModel, endpoint ->
        generateContentImage(apiKey, selectedModel, fullPrompt, endpoint)
      }
    }

  private fun generateContentImage(
    apiKey: String,
    model: String,
    prompt: String,
    endpointBase: String = API_V1BETA,
  ): Pair<ByteArray, String> {
    val cleanKey = apiKey.trim()
    require(cleanKey.isNotEmpty()) { "Gemini API Key is not set. Add it in Settings." }
    val payload =
      JSONObject().apply {
        put(
          "contents",
          JSONArray().put(
            JSONObject()
              .put("role", "user")
              .put("parts", JSONArray().put(JSONObject().put("text", prompt))),
          ),
        )
        put(
          "generationConfig",
          JSONObject().put("responseModalities", JSONArray().put("IMAGE")),
        )
      }
    val req =
      Request.Builder()
        .url("$endpointBase/models/$model:generateContent")
        .header("x-goog-api-key", cleanKey)
        .post(payload.toString().toRequestBody(jsonMedia))
        .build()
    client.newCall(req).execute().use { resp ->
      val raw = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) {
        throw GeminiApiException(resp.code, parseApiError(raw, resp.code))
      }
      val parts =
        JSONObject(raw)
          .optJSONArray("candidates")
          ?.optJSONObject(0)
          ?.optJSONObject("content")
          ?.optJSONArray("parts")
      if (parts != null) {
        for (i in 0 until parts.length()) {
          val part = parts.optJSONObject(i) ?: continue
          val inline = part.optJSONObject("inlineData") ?: part.optJSONObject("inline_data")
          if (inline != null) {
            val data = inline.optString("data")
            if (data.isNotBlank()) {
              val mime =
                inline.optString("mimeType").ifBlank {
                  inline.optString("mime_type").ifBlank { "image/png" }
                }
              return Base64.decode(data, Base64.DEFAULT) to mime
            }
          }
        }
      }
      error("$model did not return image data.")
    }
  }

  suspend fun generateTtsWav(
    apiKey: String,
    text: String,
    voiceName: String = "Charon",
    styleCue: String = "clear, steady, authoritative documentary narrator",
  ): ByteArray =
    withContext(Dispatchers.IO) {
      val spoken = text.trim()
      require(spoken.isNotEmpty()) { "TTS narration text is empty." }
      val annotation =
        JSONObject()
          .put("type", "speech_metadata")
          .put("style", styleCue)
      val contentObj =
        JSONObject()
          .put("type", "text")
          .put("text", spoken)
          .put("annotations", JSONArray().put(annotation))
      val userInput =
        JSONObject()
          .put("type", "user_input")
          .put("content", JSONArray().put(contentObj))

      runWithModelFallback(
        preferredModel = activeTtsModel,
        defaults = discoveredTtsModels + TTS_MODEL_FALLBACKS,
        endpoints = listOf(activeTtsEndpoint, API_V1BETA, API_V1),
        onSelected = { selectedModel, endpoint ->
          activeTtsModel = selectedModel
          activeTtsEndpoint = endpoint
        },
      ) { selectedModel, endpoint ->
        val payload =
          JSONObject().apply {
            put("model", selectedModel)
            put("input", JSONArray().put(userInput))
            put("response_format", JSONObject().put("type", "audio"))
            put(
              "generation_config",
              JSONObject().put(
                "speech_config",
                JSONArray().put(JSONObject().put("voice", voiceName)),
              ),
            )
          }
        val interaction = createAndAwaitInteraction(apiKey, payload, endpointBase = endpoint)
        val part =
          extractContentFromInteraction(interaction, "audio")
            ?: interaction.optJSONObject("output_audio")
            ?: error("$selectedModel did not return audio data.")
        resolveMediaBytes(apiKey, part)
      }
    }

  private suspend fun <T> runWithModelFallback(
    preferredModel: String?,
    defaults: List<String>,
    endpoints: List<String>,
    onSelected: (model: String, endpoint: String) -> Unit,
    block: suspend (model: String, endpoint: String) -> T,
  ): T {
    val models = buildFallbackOrder(preferredModel, defaults)
    val endpointList = endpoints.distinct()
    var lastError: Exception? = null
    for (model in models) {
      for (endpoint in endpointList) {
        try {
          val result = block(model, endpoint)
          onSelected(model, endpoint)
          return result
        } catch (ce: CancellationException) {
          throw ce
        } catch (apiEx: GeminiApiException) {
          lastError = apiEx
          if (!shouldSwitchModel(apiEx.httpCode, apiEx.message)) {
            throw apiEx
          }
        } catch (ioEx: IOException) {
          lastError = ioEx
        } catch (other: Exception) {
          lastError = other
          if (!shouldSwitchModel(0, other.message)) {
            throw other
          }
        }
      }
    }
    val tailMsg = lastError?.message ?: "Unknown Gemini API error"
    throw IllegalStateException("All Gemini models failed (${models.joinToString(" -> ")}): $tailMsg", lastError)
  }

  private fun imagePart(cleanBase64: String, mimeType: String = "image/jpeg"): JSONObject =
    JSONObject()
      .put("type", "image")
      .put("data", cleanBase64)
      .put("mime_type", mimeType)

  private suspend fun createAndAwaitInteraction(
    apiKey: String,
    payload: JSONObject,
    endpointBase: String = API_V1,
  ): JSONObject {
    val cleanKey = apiKey.trim()
    require(cleanKey.isNotEmpty()) { "Gemini API Key is not set. Add it in Settings." }

    val req =
      Request.Builder()
        .url("$endpointBase/interactions")
        .header("x-goog-api-key", cleanKey)
        .header("Api-Revision", REVISION_HEADER)
        .post(payload.toString().toRequestBody(jsonMedia))
        .build()

    var currentJson =
      client.newCall(req).execute().use { resp ->
        val raw = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) {
          throw GeminiApiException(resp.code, parseApiError(raw, resp.code))
        }
        JSONObject(raw)
      }

    var status = currentJson.optString("status")
    val id = currentJson.optString("id")
    while ((status == "in_progress" || status == "queued") && id.isNotBlank()) {
      delay(4000L)
      val pollReq =
        Request.Builder()
          .url("$endpointBase/interactions/$id")
          .header("x-goog-api-key", cleanKey)
          .header("Api-Revision", REVISION_HEADER)
          .get()
          .build()
      currentJson =
        client.newCall(pollReq).execute().use { resp ->
          val raw = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            throw GeminiApiException(resp.code, parseApiError(raw, resp.code))
          }
          JSONObject(raw)
        }
      status = currentJson.optString("status")
    }

    if (status == "failed" || status == "cancelled") {
      val errObj = currentJson.optJSONObject("error")
      val errMsg = errObj?.optString("message").takeIf { !it.isNullOrBlank() } ?: "Interaction $status"
      throw GeminiApiException(503, errMsg)
    }
    return currentJson
  }

  private fun resolveMediaBytes(apiKey: String, part: JSONObject): ByteArray {
    val inlineData = part.optString("data")
    if (inlineData.isNotBlank()) {
      return Base64.decode(inlineData, Base64.DEFAULT)
    }
    val uri = part.optString("uri")
    if (uri.isNotBlank()) {
      val downloadUrl =
        when {
          uri.startsWith("http://") || uri.startsWith("https://") -> {
            if (uri.contains("alt=media")) uri
            else if (uri.contains("?")) "$uri&alt=media"
            else "$uri:download?alt=media"
          }
          uri.startsWith("files/") -> "$API_V1BETA/$uri:download?alt=media"
          else -> "$API_V1BETA/files/$uri:download?alt=media"
        }
      val req =
        Request.Builder()
          .url(downloadUrl)
          .header("x-goog-api-key", apiKey.trim())
          .get()
          .build()
      client.newCall(req).execute().use { resp ->
        if (!resp.isSuccessful) {
          error("Failed to download generated media (${resp.code})")
        }
        return resp.body?.bytes() ?: error("Empty downloaded media.")
      }
    }
    error("Model output part contains neither inline data nor URI.")
  }

  private suspend fun uploadVideoAndWait(apiKey: String, file: File): String {
    val cleanKey = apiKey.trim()
    val startMeta = JSONObject().put("file", JSONObject().put("display_name", file.name))
    val startReq =
      Request.Builder()
        .url(UPLOAD_V1BETA)
        .header("x-goog-api-key", cleanKey)
        .header("X-Goog-Upload-Protocol", "resumable")
        .header("X-Goog-Upload-Command", "start")
        .header("X-Goog-Upload-Header-Content-Length", file.length().toString())
        .header("X-Goog-Upload-Header-Content-Type", "video/mp4")
        .post(startMeta.toString().toRequestBody(jsonMedia))
        .build()

    val uploadUrl =
      client.newCall(startReq).execute().use { resp ->
        if (!resp.isSuccessful) error("Files API start failed (${resp.code})")
        resp.header("X-Goog-Upload-URL") ?: error("Missing X-Goog-Upload-URL header.")
      }

    val uploadReq =
      Request.Builder()
        .url(uploadUrl)
        .header("X-Goog-Upload-Offset", "0")
        .header("X-Goog-Upload-Command", "upload, finalize")
        .post(file.asRequestBody("video/mp4".toMediaType()))
        .build()

    val uploadedMeta =
      client.newCall(uploadReq).execute().use { resp ->
        val raw = resp.body?.string().orEmpty()
        if (!resp.isSuccessful) error("Files API upload failed: ${parseApiError(raw, resp.code)}")
        JSONObject(raw).getJSONObject("file")
      }

    val name = uploadedMeta.getString("name")
    val uri = uploadedMeta.getString("uri")
    var state = uploadedMeta.optString("state")
    var attempts = 0
    while (state != "ACTIVE" && attempts < 45) {
      if (state == "FAILED") error("Uploaded video processing failed on Gemini Files API.")
      delay(2000L)
      val checkReq =
        Request.Builder()
          .url("$API_V1BETA/$name")
          .header("x-goog-api-key", cleanKey)
          .get()
          .build()
      state =
        client.newCall(checkReq).execute().use { resp ->
          val raw = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) error("Files API status check failed (${resp.code})")
          JSONObject(raw).optString("state")
        }
      attempts++
    }
    if (state != "ACTIVE") error("Timed out waiting for uploaded video to become ACTIVE.")
    return uri
  }

  private fun parseApiError(raw: String, code: Int): String {
    if (raw.isBlank()) return "HTTP $code"
    return try {
      val root = JSONObject(raw)
      root.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() } ?: raw
    } catch (_: Exception) {
      raw
    }
  }
}
