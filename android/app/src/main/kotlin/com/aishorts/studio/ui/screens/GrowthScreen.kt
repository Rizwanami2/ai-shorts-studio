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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import com.aishorts.studio.network.QueuedTopic
import com.aishorts.studio.network.YouTubeClient
import com.aishorts.studio.ui.components.StatTile
import com.aishorts.studio.ui.components.StatusPill
import com.aishorts.studio.ui.components.StudioCard
import com.aishorts.studio.ui.components.StudioSegmentedBar
import com.aishorts.studio.util.MediaHelper
import kotlinx.coroutines.launch
import java.time.Instant
import java.util.UUID

private enum class GrowthSection(val id: String, val label: String) {
  OUTLIERS("outliers", "Outliers"),
  COMMENTS("comments", "Comments"),
  ANALYTICS("analytics", "Analytics"),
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

  var channelQuery by remember { mutableStateOf("") }
  var outlierReport by remember { mutableStateOf<OutlierReport?>(null) }
  var comments by remember { mutableStateOf<List<CommentItem>>(emptyList()) }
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
        .padding(horizontal = 16.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    StudioSegmentedBar(
      items = GrowthSection.entries.map { it.id to it.label },
      selectedId = section.id,
      enabled = !isBusy,
      onSelect = { id -> section = GrowthSection.entries.first { it.id == id } },
    )

    if (isBusy) {
      LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }

    if (statusText.isNotEmpty()) {
      Text(
        statusText,
        color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
        style = MaterialTheme.typography.bodySmall,
      )
    }

    when (section) {
      GrowthSection.OUTLIERS -> {
        if (!hasYouTubeReadAccess) {
          StudioCard {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                "Connect YouTube or set a YouTube API Key in Settings.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
              )
              TextButton(onClick = onOpenSettings) { Text("Settings") }
            }
          }
        }

        StudioCard(highlighted = true) {
          OutlinedTextField(
            value = channelQuery,
            onValueChange = { channelQuery = it },
            label = { Text("Competitor Channel (@handle or URL)") },
            placeholder = { Text("e.g. @veritasium or @kurzgesagt") },
            trailingIcon = {
              if (channelQuery.isNotEmpty() && !isBusy) {
                IconButton(onClick = { channelQuery = "" }) {
                  Icon(Icons.Default.Close, contentDescription = "Clear", modifier = Modifier.size(18.dp))
                }
              }
            },
            singleLine = true,
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth(),
          )

          Button(
            onClick = {
              scope.launch {
                isBusy = true
                isError = false
                statusText = "Scanning channel median & breakout outliers..."
                youTubeClient.fetchChannelOutliers(channelQuery, maxVideos = 20)
                  .onSuccess { rep ->
                    outlierReport = rep
                    val count = rep.items.count { it.isOutlier }
                    statusText = "${rep.channelTitle}: scanned ${rep.totalScanned} videos ($count outliers)."
                  }
                  .onFailure { err ->
                    isError = true
                    statusText = err.message ?: "Outlier scan failed."
                  }
                isBusy = false
              }
            },
            enabled = !isBusy && channelQuery.isNotBlank() && hasYouTubeReadAccess,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (isBusy) "Scanning..." else "Find Breakout Topics (2.5x+)")
          }
        }

        outlierReport?.let { rep ->
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            StatTile(label = "Channel Median", value = "${rep.medianViews}", modifier = Modifier.weight(1f))
            StatTile(
              label = "Viral Outliers",
              value = "${rep.items.count { it.isOutlier }} / ${rep.totalScanned}",
              modifier = Modifier.weight(1f),
            )
          }

          rep.items.take(12).forEach { item ->
            StudioCard(highlighted = item.isOutlier) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                StatusPill(
                  text =
                    if (item.isOutlier) "OUTLIER ${String.format("%.1f", item.multiplier)}x"
                    else "${String.format("%.1f", item.multiplier)}x",
                  positive = if (item.isOutlier) true else null,
                )
                Text(
                  "${item.views} views • ${item.publishedAt}",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Text(item.title, style = MaterialTheme.typography.titleSmall)
              item.aiAngle?.let { angle ->
                Text(
                  "AI Hook Angle: $angle",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.secondary,
                )
              }
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                OutlinedButton(
                  onClick = { MediaHelper.openUrlInBrowser(context, item.url) },
                  shape = RoundedCornerShape(10.dp),
                  modifier = Modifier.weight(0.9f),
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
                  shape = RoundedCornerShape(10.dp),
                  modifier = Modifier.weight(1f),
                ) {
                  Text("AI Angle")
                }
                OutlinedButton(
                  onClick = {
                    preferences.enqueueTopic(
                      QueuedTopic(
                        id = UUID.randomUUID().toString().take(8),
                        topic = item.title,
                        durationSec = preferences.getStudioDurationSec(),
                        aspectRatio = preferences.getStudioAspectRatio(),
                        voiceId = preferences.getStudioVoiceId(),
                        addedAt = Instant.now().toString(),
                      )
                    )
                    isError = false
                    statusText = "Queued for Autopilot: ${item.title}"
                  },
                  shape = RoundedCornerShape(10.dp),
                  modifier = Modifier.weight(0.95f),
                ) {
                  Text("+ Queue")
                }
                Button(
                  onClick = { onUseTopicInStudio(item.title) },
                  shape = RoundedCornerShape(10.dp),
                  modifier = Modifier.weight(0.95f),
                ) {
                  Text("Use")
                }
              }
            }
          }
        }
      }

      GrowthSection.COMMENTS -> {
        if (!ytStatus.isAuthorized) {
          StudioCard {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                "Connect your YouTube channel in Settings to manage comments.",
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
                statusText = "Syncing recent comments..."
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
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.AutoMirrored.Filled.Comment, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Sync")
          }

          OutlinedButton(
            onClick = {
              scope.launch {
                isBusy = true
                isError = false
                statusText = "Classifying & drafting AI replies..."
                runCatching { aiText.triageComments(comments) }
                  .onSuccess { updated ->
                    comments = updated
                    statusText = "Replies drafted — approve before posting."
                  }
                  .onFailure { err ->
                    isError = true
                    statusText = "Triage error: ${err.message}"
                  }
                isBusy = false
              }
            },
            enabled = !isBusy && comments.isNotEmpty() && hasTextKey,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("AI Draft")
          }
        }

        comments.forEach { item ->
          StudioCard {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(item.author, style = MaterialTheme.typography.titleSmall)
              StatusPill(
                text = item.category.uppercase(),
                positive =
                  when (item.category.lowercase()) {
                    "idea", "question", "praise" -> true
                    "spam" -> false
                    else -> null
                  },
              )
            }
            Text(
              "On: ${item.videoTitle}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(item.text, style = MaterialTheme.typography.bodyMedium)

            item.suggestedTopic?.let { idea ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                OutlinedButton(
                  onClick = { onUseTopicInStudio(idea) },
                  shape = RoundedCornerShape(10.dp),
                  modifier = Modifier.weight(1.3f),
                ) {
                  Text("Make Short: $idea")
                }
                OutlinedButton(
                  onClick = {
                    preferences.enqueueTopic(
                      QueuedTopic(
                        id = UUID.randomUUID().toString().take(8),
                        topic = idea,
                        durationSec = preferences.getStudioDurationSec(),
                        aspectRatio = preferences.getStudioAspectRatio(),
                        voiceId = preferences.getStudioVoiceId(),
                        addedAt = Instant.now().toString(),
                      )
                    )
                    isError = false
                    statusText = "Queued: $idea"
                  },
                  shape = RoundedCornerShape(10.dp),
                  modifier = Modifier.weight(0.7f),
                ) {
                  Text("+ Queue")
                }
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
                label = { Text("Reply draft") },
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
                        statusText = "Replied to ${item.author}!"
                      }
                      .onFailure { err ->
                        isError = true
                        statusText = err.message ?: "Reply failed."
                      }
                    isBusy = false
                  }
                },
                enabled = !isBusy && item.replyDraft.isNotBlank() && ytStatus.isAuthorized,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Approve & Post")
              }
            } else {
              StatusPill(text = "Reply Posted", positive = true)
            }
          }
        }
      }

      GrowthSection.ANALYTICS -> {
        if (!ytStatus.isAuthorized) {
          StudioCard {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                "Connect YouTube in Settings to sync live analytics.",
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
                statusText = "Syncing channel stats..."
                youTubeClient.fetchChannelAnalyticsSummary(store.listVideos())
                  .onSuccess { res ->
                    analyticsSummary = res
                    statusText = "Synced ${res.syncedVideos.size} uploaded videos."
                  }
                  .onFailure { err ->
                    isError = true
                    statusText = err.message ?: "Analytics sync failed."
                  }
                isBusy = false
              }
            },
            enabled = !isBusy && ytStatus.isAuthorized,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Sync Stats")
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
                    statusText = "AI proposed a new strategy lesson."
                  }
                  .onFailure { err ->
                    isError = true
                    statusText = "Insight error: ${err.message}"
                  }
                isBusy = false
              }
            },
            enabled = !isBusy && analyticsSummary != null && hasTextKey,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.weight(1f),
          ) {
            Icon(Icons.AutoMirrored.Filled.TrendingUp, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("AI Learn")
          }
        }

        analyticsSummary?.let { sum ->
          Text(sum.channelTitle, style = MaterialTheme.typography.titleMedium)
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            StatTile(label = "Subscribers", value = "${sum.subscribers}", modifier = Modifier.weight(1f))
            StatTile(label = "Views", value = "${sum.totalViews}", modifier = Modifier.weight(1f))
            StatTile(label = "Videos", value = "${sum.totalVideos}", modifier = Modifier.weight(1f))
          }

          sum.syncedVideos.forEach { v ->
            StudioCard {
              Text(v.title, style = MaterialTheme.typography.titleSmall)
              Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusPill(text = "${v.views} views")
                StatusPill(text = "${v.likes} likes")
                StatusPill(text = "${v.comments} comments")
              }
            }
          }
        }

        proposedLesson?.let { lesson ->
          StudioCard(highlighted = true) {
            Text("Proposed Strategy Lesson", style = MaterialTheme.typography.titleSmall)
            Text(lesson, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              Button(
                onClick = {
                  preferences.addApprovedLesson(lesson)
                  approvedLessons = preferences.getApprovedLessons()
                  proposedLesson = null
                  statusText = "Lesson saved for future AI scripts!"
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f),
              ) {
                Text("Approve")
              }
              OutlinedButton(
                onClick = { proposedLesson = null },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f),
              ) {
                Text("Dismiss")
              }
            }
          }
        }

        if (approvedLessons.isNotEmpty()) {
          Text("Active Strategy Lessons", style = MaterialTheme.typography.titleSmall)
          approvedLessons.forEach { lesson ->
            StudioCard {
              Row(
                modifier = Modifier.fillMaxWidth(),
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
