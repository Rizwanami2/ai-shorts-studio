package com.aishorts.studio.network

import android.util.Base64
import com.google.gson.Gson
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
import java.util.concurrent.TimeUnit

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

    private const val API_V1 = "https://generativelanguage.googleapis.com/v1"
    private const val API_V1BETA = "https://generativelanguage.googleapis.com/v1beta"
    private const val UPLOAD_V1BETA = "https://generativelanguage.googleapis.com/upload/v1beta/files"
    private const val REVISION_HEADER = "2026-05-20"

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
      val steps = json.optJSONArray("steps") ?: return null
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
      return null
    }

    internal fun extractTextFromInteraction(json: JSONObject): String? {
      val steps = json.optJSONArray("steps") ?: return null
      val sb = StringBuilder()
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
      return sb.toString().takeIf { it.isNotBlank() }
    }
  }

  suspend fun testApiKey(apiKey: String): Result<String> =
    withContext(Dispatchers.IO) {
      runCatching {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "API key is empty." }
        val req =
          Request.Builder()
            .url("$API_V1BETA/models?pageSize=1")
            .header("x-goog-api-key", cleanKey)
            .get()
            .build()
        client.newCall(req).execute().use { resp ->
          val bodyStr = resp.body?.string().orEmpty()
          if (!resp.isSuccessful) {
            error(parseApiError(bodyStr, resp.code))
          }
          "Gemini API key verified!"
        }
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

      val payload =
        JSONObject().apply {
          put("model", MODEL_SCRIPT)
          put("input", prompt)
          put(
            "response_format",
            JSONObject().apply {
              put("type", "text")
              put("mime_type", "application/json")
              put("schema", schema)
            },
          )
        }

      val interaction = createAndAwaitInteraction(apiKey, payload)
      val rawJson =
        extractTextFromInteraction(interaction)
          ?: error("Gemini 4 Hydrogen returned empty script output.")
      gson.fromJson(rawJson, ScriptPlan::class.java)
    }

  suspend fun generateJsonText(
    apiKey: String,
    prompt: String,
    schema: JSONObject? = null,
    model: String = MODEL_SCRIPT,
  ): String =
    withContext(Dispatchers.IO) {
      val payload =
        JSONObject().apply {
          put("model", model)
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
      val interaction = createAndAwaitInteraction(apiKey, payload)
      extractTextFromInteraction(interaction)
        ?: error("Gemini returned empty response.")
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

      val payload =
        JSONObject().apply {
          put("model", MODEL_VIDEO)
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

      val interaction = createAndAwaitInteraction(apiKey, payload)
      val part =
        extractContentFromInteraction(interaction, "video")
          ?: error("Gemini Omni did not return video data.")
      val bytes = resolveMediaBytes(apiKey, part)
      val interactionId = interaction.optString("id").takeIf { it.isNotBlank() }
      bytes to interactionId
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

      val payload =
        JSONObject().apply {
          put("model", MODEL_VIDEO)
          if (!previousInteractionId.isNullOrBlank()) {
            put("previous_interaction_id", previousInteractionId)
            put("input", cleanPrompt)
          } else {
            val fileUri = uploadVideoAndWait(apiKey, sourceFile)
            put(
              "input",
              JSONArray().apply {
                put(
                  JSONObject()
                    .put("type", "video")
                    .put("uri", fileUri)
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

      val interaction = createAndAwaitInteraction(apiKey, payload)
      val part =
        extractContentFromInteraction(interaction, "video")
          ?: error("Gemini Omni extension returned no video data.")
      val bytes = resolveMediaBytes(apiKey, part)
      val newId = interaction.optString("id").takeIf { it.isNotBlank() }
      bytes to newId
    }

  suspend fun generateKeyframeImage(
    apiKey: String,
    prompt: String,
    aspectRatio: String = "9:16",
  ): Pair<ByteArray, String> =
    withContext(Dispatchers.IO) {
      val cleanRatio = if (aspectRatio == "16:9") "16:9" else "9:16"
      val payload =
        JSONObject().apply {
          put("model", MODEL_IMAGE)
          put(
            "input",
            "${prompt.trim()}. Ultra-clean photorealistic cinematic frame, zero text overlays, zero watermarks.",
          )
          put(
            "response_format",
            JSONObject().apply {
              put("type", "image")
              put("aspect_ratio", cleanRatio)
              put("image_size", "1K")
            },
          )
        }

      val interaction = createAndAwaitInteraction(apiKey, payload, endpointBase = API_V1BETA)
      val part =
        extractContentFromInteraction(interaction, "image")
          ?: interaction.optJSONObject("output_image")
          ?: error("Gemini image model did not return image data.")
      val bytes = resolveMediaBytes(apiKey, part)
      val mimeType = part.optString("mime_type").ifBlank { "image/png" }
      bytes to mimeType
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
      val payload =
        JSONObject().apply {
          put("model", MODEL_TTS)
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
      val interaction = createAndAwaitInteraction(apiKey, payload, endpointBase = API_V1BETA)
      val part =
        extractContentFromInteraction(interaction, "audio")
          ?: interaction.optJSONObject("output_audio")
          ?: error("Gemini TTS did not return audio data.")
      resolveMediaBytes(apiKey, part)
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
          error(parseApiError(raw, resp.code))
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
            error(parseApiError(raw, resp.code))
          }
          JSONObject(raw)
        }
      status = currentJson.optString("status")
    }

    if (status == "failed" || status == "cancelled") {
      val errObj = currentJson.optJSONObject("error")
      val errMsg = errObj?.optString("message").takeIf { !it.isNullOrBlank() } ?: "Interaction $status"
      error(errMsg)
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
