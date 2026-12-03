package com.aishorts.studio.service

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.aishorts.studio.data.AppPreferences
import java.time.LocalDate

class AutopilotJobService : JobService() {

  override fun onStartJob(params: JobParameters?): Boolean {
    val prefs = AppPreferences(applicationContext)
    if (!prefs.isDailyAutopilotEnabled() || prefs.getGeminiApiKey().isBlank()) {
      return false
    }
    val today = LocalDate.now().toString()
    if (prefs.getLastAutopilotRunDate() == today && prefs.getTopicQueue().isEmpty()) {
      return false
    }
    prefs.setLastAutopilotRunDate(today)
    VideoRenderService.startQueueRender(
      context = applicationContext,
      autoUpload = prefs.isAutoUploadEnabled(),
      privacy = prefs.getAutoUploadPrivacy(),
    )
    jobFinished(params, false)
    return false
  }

  override fun onStopJob(params: JobParameters?): Boolean = false

  companion object {
    private const val JOB_ID = 9204
    private const val DAILY_INTERVAL_MS = 24L * 60L * 60L * 1000L

    fun syncSchedule(context: Context, enabled: Boolean) {
      val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
      if (!enabled) {
        scheduler.cancel(JOB_ID)
        return
      }
      val component = ComponentName(context, AutopilotJobService::class.java)
      val info =
        JobInfo.Builder(JOB_ID, component)
          .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
          .setPersisted(true)
          .setPeriodic(DAILY_INTERVAL_MS, 2L * 60L * 60L * 1000L)
          .build()
      scheduler.schedule(info)
    }
  }
}
