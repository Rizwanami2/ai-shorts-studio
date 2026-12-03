package com.aishorts.studio.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.aishorts.studio.data.AppPreferences
import com.aishorts.studio.data.LocalShortsStore
import com.aishorts.studio.network.AiTextClient
import com.aishorts.studio.network.ChannelAnalyticsSummary
import com.aishorts.studio.network.CommentItem
import com.aishorts.studio.network.OutlierReport
import com.aishorts.studio.network.YouTubeClient
import com.aishorts.studio.util.MediaHelper
import kotlinx.coroutines.launch

private enum class GrowthSection(val label: String) {
  OUTLIERS("Outlier Radar"),
  COMMENTS("Comments AI"),
  ANALYTICS("Analytics & Learn"),
}

@Composable
fun GrowthScreen(
  preferences: AppPreferences,
  store: LocalShortsStore,
  youTubeClient: YouTubeClient,
  aiText: AiTextClient,
  onUseTopicInStudio: (String) -> Unit,
  onOpenSettings: () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()

  var section by remember { mutableStateOf(GrowthSection.OUTLIERS) }
  var isBusy by remember { mutableStateOf(false) }
  var statusText by remember { mutableStateOf("") }
  var isError by remember { mutableStateOf(false) }

  // Outlier Radar state
  var channelQuery by remember { mutableStateOf("") }
  var outlierReport by remember { mutableStateOf<OutlierReport?>(null) }

  // Comments AI state
  var comments by remember { mutableStateOf<List<CommentItem>>(emptyList()) }

  // Analytics & Learning state
  var analyticsSummary by remember { mutableStateOf<ChannelAnalyticsSummary?>(null) }
  var proposedLesson by remember { mutableStateOf<String?>(null) }
  var approvedLessons by remember { mutableStateOf(preferences.getApprovedLessons()) }

  val ytStatus = youTubeClient.getStatus()
  val hasYouTubeReadAccess = ytStatus.isAuthorized || preferences.getYouTubePublicApiKey().isNotEmpty()
  val hasTextKey = preferences.getProviderApiKey(preferences.getTextProvider()).isNotEmpty()

  Column(
    modifier =
      Modifier.fillMaxSize()
        .verticalScroll(rememberScrollState())
        .padding(16.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      GrowthSection.entries.forEach { tab ->
        FilterChip(
          selected = section == tab,
          enabled = !isBusy,
          onClick = { section = tab },
          label = { Text(tab.label) },
        )
      }
    }

    if (statusText.isNotEmpty()) {
      Text(
        statusText,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.bodySmall,
      )
    }

    when (section) {
      GrowthSection.OUTLIERS -> {
        if (!hasYouTubeReadAccess) {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(12.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                "Connect YouTube or add a YouTube Public API Key in Settings to scan channels.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
              )
              TextButton(onClick = onOpenSettings) { Text("Settings") }
            }
          }
        }

        OutlinedTextField(
          value = channelQuery,
          onValueChange = { channelQuery = it },
          label = { Text("Competitor Channel (@handle, URL, or Name)") },
          placeholder = { Text("e.g. @veritasium or @kurzgesagt") },
          singleLine = true,
          enabled = !isBusy,
          modifier = Modifier.fillMaxWidth(),
        )

        Button(
          onClick = {
            scope.launch {
              isBusy = true
              isError = false
              statusText = "Scanning recent uploads & calculating channel median..."
              youTubeClient.fetchChannelOutliers(channelQuery, maxVideos = 20)
                .onSuccess { rep ->
                  outlierReport = rep
                  val count = rep.items.count { it.isOutlier }
                  statusText =
                    "Scanned ${rep.totalScanned} videos on ${rep.channelTitle} (median: ${rep.medianViews} views, $count outliers >= 2.5x)."
                }
                .onFailure { err ->
                  isError = true
                  statusText = err.message ?: "Outlier scan failed."
                }
              isBusy = false
            }
          },
          enabled = !isBusy && channelQuery.isNotBlank() && hasYouTubeReadAccess,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Icon(Icons.Default.Search, contentDescription = null)
          Spacer(Modifier.width(8.dp))
          Text(if (isBusy) "Scanning Channel..." else "Find Viral Outliers (2.5x+ Median)")
        }

        outlierReport?.let { rep ->
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(12.dp)) {
              Text(rep.channelTitle, style = MaterialTheme.typography.titleMedium)
              Text(
                "Channel Median: ${rep.medianViews} views • ${rep.items.count { it.isOutlier }} Breakout Outliers",
                style = MaterialTheme.typography.bodySmall,
              )
            }
          }

          rep.items.take(12).forEach { item ->
            Card(modifier = Modifier.fillMaxWidth()) {
              Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    if (item.isOutlier) "OUTLIER ${String.format("%.1f", item.multiplier)}x"
                    else "${String.format("%.1f", item.multiplier)}x median",
                    style = MaterialTheme.typography.labelLarge,
                    color =
                      if (item.isOutlier) MaterialTheme.colorScheme.primary
                      else MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  Text("${item.views} views • ${item.publishedAt}", style = MaterialTheme.typography.bodySmall)
                }
                Text(item.title, style = MaterialTheme.typography.titleSmall)
                item.aiAngle?.let { angle ->
                  Text(
                    "AI Angle: $angle",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  OutlinedButton(
                    onClick = { MediaHelper.openUrlInBrowser(context, item.url) },
                    modifier = Modifier.weight(1f),
                  ) {
                    Text("Watch")
                  }
                  OutlinedButton(
                    onClick = {
                      scope.launch {
                        isBusy = true
                        isError = false
                        runCatching { aiText.analyzeOutlierAngle(item) }
                          .onSuccess { angle ->
                            val updated =
                              rep.items.map { cur ->
                                if (cur.videoId == item.videoId) cur.copy(aiAngle = angle) else cur
                              }
                            outlierReport = rep.copy(items = updated)
                          }
                          .onFailure { err ->
                            isError = true
                            statusText = "AI angle error: ${err.message}"
                          }
                        isBusy = false
                      }
                    },
                    enabled = !isBusy && hasTextKey,
                    modifier = Modifier.weight(1f),
                  ) {
                    Text("AI Angle")
                  }
                  Button(
                    onClick = { onUseTopicInStudio(item.title) },
                    modifier = Modifier.weight(1.1f),
                  ) {
                    Text("Make Short")
                  }
                }
              }
            }
          }
        }
      }

      GrowthSection.COMMENTS -> {
        if (!ytStatus.isAuthorized) {
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(12.dp),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                "Connect your YouTube channel in Settings to read & reply to comments.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
              )
              TextButton(onClick = onOpenSettings) { Text("Settings") }
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Button(
            onClick = {
              scope.launch {
                isBusy = true
                isError = false
                statusText = "Loading recent channel comments..."
                youTubeClient.fetchChannelComments(20)
                  .onSuccess { list ->
                    comments = list
                    statusText = "Loaded ${list.size} comments."
                  }
                  .onFailure { err ->
                    isError = true
                    statusText = err.message ?: "Failed to load comments."
                  }
                isBusy = false
              }
            },
            enabled = !isBusy && ytStatus.isAuthorized,
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.AutoMirrored.Filled.Comment, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Sync Comments")
          }

          OutlinedButton(
            onClick = {
              scope.launch {
                isBusy = true
                isError = false
                statusText = "Triaging comments & drafting AI replies..."
                runCatching { aiText.triageComments(comments) }
                  .onSuccess { updated ->
                    comments = updated
                    statusText = "AI classified comments & drafted replies. Review before posting."
                  }
                  .onFailure { err ->
                    isError = true
                    statusText = "Comment triage error: ${err.message}"
                  }
                isBusy = false
              }
            },
            enabled = !isBusy && comments.isNotEmpty() && hasTextKey,
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Default.AutoAwesome, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("AI Draft Replies")
          }
        }

        comments.forEach { item ->
          Card(modifier = Modifier.fillMaxWidth()) {
            Column(
              modifier = Modifier.padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text("${item.author} • ${item.category.uppercase()}", style = MaterialTheme.typography.labelMedium)
                Text(item.publishedAt, style = MaterialTheme.typography.bodySmall)
              }
              Text(
                "On: ${item.videoTitle}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(item.text, style = MaterialTheme.typography.bodyMedium)

              item.suggestedTopic?.let { idea ->
                OutlinedButton(
                  onClick = { onUseTopicInStudio(idea) },
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Text("Turn Audience Idea into Short: $idea")
                }
              }

              if (!item.replyPosted) {
                OutlinedTextField(
                  value = item.replyDraft,
                  onValueChange = { draft ->
                    comments = comments.map { cur ->
                      if (cur.commentId == item.commentId) cur.copy(replyDraft = draft) else cur
                    }
                  },
                  label = { Text("Reply draft (requires your approval)") },
                  minLines = 2,
                  modifier = Modifier.fillMaxWidth(),
                )
                Button(
                  onClick = {
                    scope.launch {
                      isBusy = true
                      isError = false
                      youTubeClient.postCommentReply(item.commentId, item.replyDraft)
                        .onSuccess {
                          comments = comments.map { cur ->
                            if (cur.commentId == item.commentId) cur.copy(replyPosted = true) else cur
                          }
                          statusText = "Reply posted to ${item.author}!"
                        }
                        .onFailure { err ->
                          isError = true
                          statusText = err.message ?: "Failed to post reply."
                        }
                      isBusy = false
                    }
                  },
                  enabled = !isBusy && item.replyDraft.isNotBlank() && ytStatus.isAuthorized,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Icon(Icons.Default.Check, contentDescription = null)
                  Spacer(Modifier.width(6.dp))
                  Text("Approve & Post Reply")
                }
              } else {
                Text(
                  "Reply posted!",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
            }
          }
        }
      }

      GrowthSection.ANALYTICS -> {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Button(
            onClick = {
              scope.launch {
                isBusy = true
                isError = false
                statusText = "Syncing YouTube channel & uploaded Shorts metrics..."
                youTubeClient.fetchChannelAnalyticsSummary(store.listVideos())
                  .onSuccess { res ->
                    analyticsSummary = res
                    statusText = "Synced ${res.syncedVideos.size} uploaded Shorts."
                  }
                  .onFailure { err ->
                    isError = true
                    statusText = err.message ?: "Analytics sync failed."
                  }
                isBusy = false
              }
            },
            enabled = !isBusy && ytStatus.isAuthorized,
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Default.Refresh, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Sync YouTube Stats")
          }

          OutlinedButton(
            onClick = {
              val sum = analyticsSummary ?: return@OutlinedButton
              scope.launch {
                isBusy = true
                isError = false
                runCatching { aiText.generateLearningLesson(sum) }
                  .onSuccess { lesson ->
                    proposedLesson = lesson
                    statusText = "AI Learning Loop proposed a lesson — approve to apply it in Studio."
                  }
                  .onFailure { err ->
                    isError = true
                    statusText = "Learning insight error: ${err.message}"
                  }
                isBusy = false
              }
            },
            enabled = !isBusy && analyticsSummary != null && hasTextKey,
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.AutoMirrored.Filled.TrendingUp, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Learning Loop")
          }
        }

        analyticsSummary?.let { sum ->
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
              Text(sum.channelTitle, style = MaterialTheme.typography.titleMedium)
              Text(
                "Subscribers: ${sum.subscribers} • Total Views: ${sum.totalViews} • Videos: ${sum.totalVideos}",
                style = MaterialTheme.typography.bodySmall,
              )
            }
          }

          sum.syncedVideos.forEach { v ->
            Card(modifier = Modifier.fillMaxWidth()) {
              Column(modifier = Modifier.padding(12.dp)) {
                Text(v.title, style = MaterialTheme.typography.titleSmall)
                Text(
                  "Views: ${v.views} • Likes: ${v.likes} • Comments: ${v.comments}",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }

        proposedLesson?.let { lesson ->
          Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
              Text("Proposed Strategy Lesson", style = MaterialTheme.typography.titleSmall)
              Text(lesson, style = MaterialTheme.typography.bodyMedium)
              Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                  onClick = {
                    preferences.addApprovedLesson(lesson)
                    approvedLessons = preferences.getApprovedLessons()
                    proposedLesson = null
                    statusText = "Lesson approved! Future AI scripts will follow it."
                  },
                  modifier = Modifier.weight(1f),
                ) {
                  Text("Approve Lesson")
                }
                OutlinedButton(
                  onClick = { proposedLesson = null },
                  modifier = Modifier.weight(1f),
                ) {
                  Text("Dismiss")
                }
              }
            }
          }
        }

        if (approvedLessons.isNotEmpty()) {
          Text("Active Approved Channel Lessons", style = MaterialTheme.typography.titleSmall)
          approvedLessons.forEach { lesson ->
            Card(modifier = Modifier.fillMaxWidth()) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(lesson, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                IconButton(
                  onClick = {
                    preferences.removeApprovedLesson(lesson)
                    approvedLessons = preferences.getApprovedLessons()
                  }
                ) {
                  Icon(Icons.Default.Delete, contentDescription = "Remove lesson", modifier = Modifier.size(18.dp))
                }
              }
            }
          }
        }
      }
    }
  }
}
