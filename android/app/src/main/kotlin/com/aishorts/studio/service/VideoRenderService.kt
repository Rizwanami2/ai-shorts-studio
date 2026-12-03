package com.aishorts.studio.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.aishorts.studio.MainActivity
import com.aishorts.studio.data.AppPreferences
import com.aishorts.studio.data.ChannelRecipes
import com.aishorts.studio.network.QueuedTopic
import com.aishorts.studio.network.ScriptPlan
import com.google.gson.Gson
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class VideoRenderService : Service() {

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var activeJob: Job? = null
  private val gson = Gson()

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onCreate() {
    super.onCreate()
    ensureNotificationChannel()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_CANCEL -> {
        activeJob?.cancel()
        stopSelf()
        return START_NOT_STICKY
      }
      ACTION_RUN_QUEUE -> {
        val autoUpload = intent.getBooleanExtra(EXTRA_AUTO_UPLOAD, true)
        val privacy = intent.getStringExtra(EXTRA_PRIVACY) ?: "private"
        startAsForeground("Running Topic Queue", "Preparing batch generation...", 5)
        startQueueJob(autoUpload, privacy)
      }
      ACTION_RENDER_SINGLE -> {
        val reqJson = intent.getStringExtra(EXTRA_REQUEST_JSON)
        val request = reqJson?.let { runCatching { gson.fromJson(it, RenderRequest::class.java) }.getOrNull() }
        if (request == null) {
          stopSelf()
          return START_NOT_STICKY
        }
        startAsForeground(request.topic.take(40), "Starting cloud video render...", 4)
        startSingleJob(request)
      }
      else -> stopSelf()
    }
    return START_NOT_STICKY
  }

  private fun startSingleJob(request: RenderRequest) {
    activeJob?.cancel()
    activeJob =
      serviceScope.launch {
        val wakeLock = acquireWakeLock()
        try {
          val engine = VideoRenderEngine(applicationContext)
          engine.renderSingle(request) { title, detail, pct ->
            updateNotification(title, detail, pct, ongoing = pct < 100)
          }
        } catch (_: CancellationException) {
          updateNotification("Render cancelled", "Completed chapters kept for resume.", 0, ongoing = false)
        } catch (e: Exception) {
          updateNotification("Render failed", e.message ?: "Unknown error", 0, ongoing = false)
        } finally {
          wakeLock?.let { if (it.isHeld) it.release() }
          stopForeground(STOP_FOREGROUND_DETACH)
          stopSelf()
        }
      }
  }

  private fun startQueueJob(autoUploadOverride: Boolean?, privacyOverride: String?) {
    activeJob?.cancel()
    activeJob =
      serviceScope.launch {
        val wakeLock = acquireWakeLock()
        val prefs = AppPreferences(applicationContext)
        val engine = VideoRenderEngine(applicationContext)
        try {
          var queue = prefs.getTopicQueue()
          if (queue.isEmpty()) {
            val chipIdx = prefs.getAndAdvanceAutopilotChipCursor(ChannelRecipes.QUICK_TOPIC_CHIPS.size)
            val fallbackTopic = ChannelRecipes.QUICK_TOPIC_CHIPS[chipIdx]
            queue =
              listOf(
                QueuedTopic(
                  id = "autopilot-${System.currentTimeMillis()}",
                  topic = fallbackTopic,
                  durationSec = prefs.getStudioDurationSec(),
                  aspectRatio = prefs.getStudioAspectRatio(),
                  voiceId = prefs.getStudioVoiceId(),
                )
              )
          }
          val total = queue.size
          for ((index, queued) in queue.withIndex()) {
            RenderStateBus.update {
              it.copy(
                isRunning = true,
                isQueueMode = true,
                queueRemaining = total - index,
                activeTopic = queued.topic,
              )
            }
            val req =
              RenderRequest(
                topic = queued.topic,
                durationSec = queued.durationSec,
                aspectRatio = queued.aspectRatio,
                resolution = prefs.getStudioResolution(),
                voiceId = queued.voiceId,
                language = prefs.getStudioLanguage(),
                style = prefs.getStudioStyle(),
                recipeId = prefs.getStudioRecipeId(),
                themeId = ChannelRecipes.VISUAL_THEMES[prefs.peekThemeIndex(ChannelRecipes.VISUAL_THEMES.size)].id,
                autoRotateTheme = prefs.isAutoRotateTheme(),
                narratedMode = true,
                useLockedTts = prefs.isLockedTtsVoiceEnabled(),
                autoUploadToYouTube = autoUploadOverride ?: prefs.isAutoUploadEnabled(),
                uploadPrivacy = privacyOverride ?: prefs.getAutoUploadPrivacy(),
              )
            engine.renderSingle(req) { title, detail, pct ->
              updateNotification("Queue ${index + 1}/$total: $title", detail, pct, ongoing = true)
            }
            prefs.removeQueuedTopic(queued.id)
          }
          val remainingCount = prefs.getTopicQueue().size
          RenderStateBus.update {
            it.copy(
              isRunning = false,
              isQueueMode = false,
              queueRemaining = remainingCount,
              statusText = "Queue complete! Processed $total topic(s).",
            )
          }
          updateNotification("Queue complete", "Processed $total queued video(s).", 100, ongoing = false)
        } catch (_: CancellationException) {
          RenderStateBus.update { it.copy(isRunning = false, isQueueMode = false) }
          updateNotification("Queue paused", "Remaining items preserved in queue.", 0, ongoing = false)
        } catch (e: Exception) {
          RenderStateBus.update {
            it.copy(
              isRunning = false,
              isQueueMode = false,
              isError = true,
              statusText = "Queue stopped: ${e.message}",
            )
          }
          updateNotification("Queue failed", e.message ?: "Error", 0, ongoing = false)
        } finally {
          wakeLock?.let { if (it.isHeld) it.release() }
          stopForeground(STOP_FOREGROUND_DETACH)
          stopSelf()
        }
      }
  }

  private fun acquireWakeLock(): PowerManager.WakeLock? =
    runCatching {
      val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
      pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AIShortsStudio::RenderWakeLock").apply {
        acquire(60 * 60 * 1000L) // max 1h safety cap
      }
    }.getOrNull()

  private fun startAsForeground(title: String, text: String, progress: Int) {
    val notification = buildNotification(title, text, progress, ongoing = true)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      startForeground(
        NOTIFICATION_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
      )
    } else {
      startForeground(NOTIFICATION_ID, notification)
    }
  }

  private fun updateNotification(title: String, text: String, progress: Int, ongoing: Boolean) {
    val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    mgr.notify(NOTIFICATION_ID, buildNotification(title, text, progress, ongoing))
  }

  private fun buildNotification(title: String, text: String, progress: Int, ongoing: Boolean): Notification {
    val openIntent =
      PendingIntent.getActivity(
        this,
        1,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )
    val cancelIntent =
      PendingIntent.getService(
        this,
        2,
        Intent(this, VideoRenderService::class.java).setAction(ACTION_CANCEL),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
      )
    val builder =
      NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.ic_media_play)
        .setContentTitle(title)
        .setContentText(text)
        .setOnlyAlertOnce(true)
        .setOngoing(ongoing)
        .setContentIntent(openIntent)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text))
    if (ongoing) {
      builder.setProgress(100, progress.coerceIn(0, 100), false)
      builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Cancel", cancelIntent)
    } else {
      builder.setProgress(0, 0, false)
      builder.setAutoCancel(true)
    }
    return builder.build()
  }

  private fun ensureNotificationChannel() {
    val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    val ch =
      NotificationChannel(
        CHANNEL_ID,
        "AI Video Cloud Rendering",
        NotificationManager.IMPORTANCE_LOW,
      )
    mgr.createNotificationChannel(ch)
  }

  override fun onDestroy() {
    super.onDestroy()
    serviceScope.cancel()
  }

  companion object {
    private const val CHANNEL_ID = "ai_video_render_channel"
    private const val NOTIFICATION_ID = 4102
    private const val ACTION_RENDER_SINGLE = "com.aishorts.studio.action.RENDER_SINGLE"
    private const val ACTION_RUN_QUEUE = "com.aishorts.studio.action.RUN_QUEUE"
    private const val ACTION_CANCEL = "com.aishorts.studio.action.CANCEL_RENDER"
    private const val EXTRA_REQUEST_JSON = "extra_request_json"
    private const val EXTRA_AUTO_UPLOAD = "extra_auto_upload"
    private const val EXTRA_PRIVACY = "extra_privacy"

    fun startSingleRender(context: Context, request: RenderRequest) {
      val intent =
        Intent(context, VideoRenderService::class.java)
          .setAction(ACTION_RENDER_SINGLE)
          .putExtra(EXTRA_REQUEST_JSON, Gson().toJson(request))
      context.startForegroundService(intent)
    }

    fun startQueueRender(context: Context, autoUpload: Boolean, privacy: String) {
      val intent =
        Intent(context, VideoRenderService::class.java)
          .setAction(ACTION_RUN_QUEUE)
          .putExtra(EXTRA_AUTO_UPLOAD, autoUpload)
          .putExtra(EXTRA_PRIVACY, privacy)
      context.startForegroundService(intent)
    }

    fun cancelRender(context: Context) {
      val intent = Intent(context, VideoRenderService::class.java).setAction(ACTION_CANCEL)
      context.startService(intent)
    }
  }
}
