# AI Shorts Studio (Standalone Online Android App)

100% standalone, 100% online Android application (**zero backend server required**). Built with an Obsidian Dark & Antique Gold Material 3 interface (`Theme.kt`), all heavy AI video and audio generation runs directly in Google's cloud so your phone stays fast and cool:

- **Studio (100% Autonomous AI Video Engine)**
  - **100% Autonomous AI Video Workflow**: unified Create screen (no separate `Link -> Video` or manual `From Image` pickers) where AI writes the script, scene breakdown, camera motion, sound design / SFX cues, voice selection, and keyframe images end-to-end
  - **Automatic AI Keyframe Image-to-Video**: scenes flagged for `Image→Video` automatically generate AI keyframe images (`GeminiRestClient.generateKeyframeImage`) and feed them into `gemini-omni-1.2-flash` (with cached `kf_XX.bin` resume for chapters and automatic fallback to text-to-video on transient errors)
  - **Formats & Durations (Up to 10 Min / `600s`)**: `9:16` Vertical Shorts/Reels AND `16:9` Widescreen Videos with duration presets (`15s`, `30s`, `1m`, `2m`, `5m`, `8m`, `10m`) plus custom `1–10 min` slider
  - **Chaptered Long-Form & Duration-Synced Auto Script Engine**: `AiTextClient.generateAutoScriptForDuration(...)` automatically scales scene count, spoken word budget (~2.4 words/sec), and narrative pacing (`15s` Shorts -> `10m` Documentary) to match your selected video duration — and auto re-times an active script whenever you change duration presets. Durations above `15s` batch up to 40 chapters with checkpoint caching (safe Cancel & Resume) and losslessly concatenate the MP4 chapters on-device via `MediaExtractor` + `MediaMuxer` (zero re-encoding)
  - **6 Repetitious-Safe Visual Templates (`Auto-Rotate`)**: *Blueprint Cyan*, *Torchlight Stone*, *Telegraph Noir*, *Crimson Lore*, *Abyssal Sonar*, and *Desert Copper* — auto-matched or auto-rotated per video to help satisfy YouTube's Repetitious Content policy
  - **Charon & Cloud Voice Vibes**: 1-tap inline voice selector on the Studio pill bar + Customize sheet featuring *Auto (AI Picks)*, *Charon*, *Dark Onyx*, *Warm Baritone*, *Thriller Blend*, and *Punchy Mystery*
  - **Channel Recipes & Quick Topic Chips**: *Lost Relics*, *AI & Tech*, *History*, *Storytime*, *Quiz / Facts*, *Repo / App*, *Custom*
  - **Scene-by-Scene Script Repair & SEO Preflight**: inspect AI sound direction, per-scene SFX/camera cues, and `AI Image→Video` badges, edit or regenerate individual scenes, and boost title/hashtags before generation
  - **Automatic Gemini Model Failover (`Auto-Switch`)**: script, video, image, and TTS requests automatically detect quota/rate-limit/model-unavailable/outage errors (`429`, `404`, `503`, etc.) and fail over across verified Gemini models (`gemini-4-hydrogen -> gemini-4-neon -> gemini-3.8-flash -> ...`, `gemini-omni-1.2-flash -> 1.1-flash`, `gemini-nano-banana-2.1 -> 3.1-flash-image`, `gemini-3.8-flash-tts -> 3.8-flash-lite-tts`), locking onto the working model automatically across chapters and showing live active models in Settings
  - **Optional Extra Text AI Providers**: Gemini (`gemini-4-hydrogen`) default, with optional OpenAI, OpenRouter, or DeepSeek support for text scripts while cloud video runs on `gemini-omni-1.2-flash`
  - **Locked Gemini TTS Voice (`Charon` & Studio Voices)**: toggle **Locked Studio TTS Voice** in Customize to synthesize uniform narration (`gemini-3.8-flash-tts`, e.g. `Charon`) across all 40 chapters and mix it cleanly over an attenuated SFX/ambient bed without voice drift
  - **Background Foreground Rendering + Topic Queue & Daily Autopilot**: renders up to 10-minute jobs in a Foreground Service (`VideoRenderService`) with live notification progress + Cancel, queues topics directly from Studio or Growth outliers, persists your sticky Studio settings (`AppPreferences`), appends clickable `00:00` YouTube Chapter Timestamps, and supports scheduled Daily Autopilot (`AutopilotJobService`)
  - **Auto-Generated Thumbnail, Title, Description & Hashtags + Direct & Scheduled Peak IST Upload**: every video automatically produces an AI keyframe thumbnail + branded Cover PNG, title, SEO description (with timestamps), and `#hashtags`, ready to upload immediately or schedule to Peak IST (`publishAt` for `5:30 AM IST` / `6:30 AM IST`) including custom YouTube thumbnail upload (`thumbnails/set`), backed by a `>= 2m` render quota preview and a **Chapter Render Cache** cleaner in Settings (`v1.3.0` / `versionCode = 4`)
- **Branded Cover PNG & Upload Package**
  - Lightweight single-frame **Cover PNG** generator (`CoverGenerator.kt`) with your customizable Brand Stamp, saveable directly to `Pictures/AIShortsStudio`
  - Includes Dark/Light **YouTube Feed Simulator**, **10-Language Translation + `.srt` Captions**, **Facebook Reels Caption**, **A/B Pinned Comment**, **Peak IST Schedule Slots** (`5:30 AM IST` / `6:30 AM IST`), and a **Publish Review Gate** with synthetic-content disclosure reminder
- **Growth Studio (Outlier Radar, Comments AI & Learning Loop)**
  - Scan competitor channels for `2.5x+` breakout outlier topics, triage comments & approve drafted replies, and approve AI strategy lessons from live YouTube stats
- **GitHub Releases Auto-Update (Built into Settings)**
  - Set your `owner/repo` in **Settings -> App Auto-Update**; whenever you publish a new GitHub Release with an `.apk` asset and higher version tag, the app detects, downloads, and launches Android's installer automatically

## Setup on Your Android Phone

1. Install `app-debug.apk` on your Android phone (Android 8.0+ / API 26+).
2. Open **Settings**:
   - Paste your **Gemini API Key** from [Google AI Studio](https://aistudio.google.com/) and tap **Save Key** / **Test Key**.
   - *(Optional)* Configure **Cover PNG Brand Stamp**, **Channel Strategy**, **GitHub Repo (`owner/repo`)**, **YouTube Public API Key**, and Desktop OAuth `client_secrets.json`.

## Pushing App Updates via GitHub Releases (GitHub Actions)

1. Bump `versionCode` and `versionName` (e.g., `"1.2.0"`) in [android/app/build.gradle.kts](android/app/build.gradle.kts) and push to `main`.
2. Either push a version tag (`git tag v1.2.0 && git push origin v1.2.0`) **or** open **Actions -> Build & Release Android APK -> Run workflow**, enter `v1.2.0`, and click **Run workflow**.
3. GitHub Actions signs the release APK using your permanent `ANDROID_KEYSTORE_*` GitHub Secrets, verifies unit tests, and attaches `.apk` + `.sha256`.
4. The app verifies GitHub HTTPS host, `SHA-256` digest, package name, anti-downgrade `versionCode`, and matching signing certificate before installing updates.
