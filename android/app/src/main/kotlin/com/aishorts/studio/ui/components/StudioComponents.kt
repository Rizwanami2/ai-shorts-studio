package com.aishorts.studio.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aishorts.studio.network.YouTubeClient
import com.aishorts.studio.ui.theme.ObsidianBorder
import com.aishorts.studio.ui.theme.SuccessContainer
import com.aishorts.studio.ui.theme.SuccessGreen

@Composable
fun StudioCard(
  modifier: Modifier = Modifier,
  highlighted: Boolean = false,
  content: @Composable ColumnScope.() -> Unit,
) {
  Card(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(20.dp),
    elevation = CardDefaults.cardElevation(defaultElevation = if (highlighted) 4.dp else 0.dp),
    border =
      BorderStroke(
        width = 1.dp,
        color = if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else ObsidianBorder,
      ),
    colors =
      CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surface,
      ),
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
      content = content,
    )
  }
}

@Composable
fun StudioSegmentedBar(
  items: List<Pair<String, String>>,
  selectedId: String,
  enabled: Boolean = true,
  onSelect: (String) -> Unit,
) {
  Surface(
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceVariant,
    border = BorderStroke(1.dp, ObsidianBorder),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.padding(4.dp),
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      items.forEach { (id, label) ->
        val selected = id == selectedId
        Box(
          modifier =
            Modifier.weight(1f)
              .clip(RoundedCornerShape(12.dp))
              .background(
                if (selected) MaterialTheme.colorScheme.primary else Color.Transparent
              )
              .clickable(enabled = enabled) { onSelect(id) }
              .padding(vertical = 10.dp, horizontal = 6.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color =
              if (selected) MaterialTheme.colorScheme.onPrimary
              else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

@Composable
fun StatusPill(
  text: String,
  positive: Boolean? = null,
  icon: ImageVector? = null,
  modifier: Modifier = Modifier,
) {
  val bg =
    when (positive) {
      true -> SuccessContainer
      false -> MaterialTheme.colorScheme.errorContainer
      null -> MaterialTheme.colorScheme.surfaceVariant
    }
  val fg =
    when (positive) {
      true -> SuccessGreen
      false -> MaterialTheme.colorScheme.onErrorContainer
      null -> MaterialTheme.colorScheme.onSurfaceVariant
    }
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(50),
    color = bg,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (icon != null) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(5.dp))
      }
      Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = fg,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
fun StatTile(
  label: String,
  value: String,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceVariant,
    border = BorderStroke(1.dp, ObsidianBorder),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Text(
        text = value,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.primary,
        maxLines = 1,
      )
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
      )
    }
  }
}

@Composable
fun ExpandableSectionCard(
  title: String,
  subtitle: String,
  icon: ImageVector,
  initiallyExpanded: Boolean = false,
  badge: @Composable (() -> Unit)? = null,
  content: @Composable ColumnScope.() -> Unit,
) {
  var expanded by remember { mutableStateOf(initiallyExpanded) }
  StudioCard {
    Row(
      modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        modifier = Modifier.weight(1f),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
          Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(8.dp).size(20.dp),
          )
        }
        Spacer(Modifier.width(12.dp))
        Column {
          Text(title, style = MaterialTheme.typography.titleMedium)
          Text(
            subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
      }
      if (badge != null) {
        Spacer(Modifier.width(8.dp))
        badge()
      }
      Spacer(Modifier.width(4.dp))
      Icon(
        if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    AnimatedVisibility(visible = expanded) {
      Column(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Spacer(Modifier.height(2.dp))
        content()
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PublishPrivacyAndScheduleSection(
  privacyMode: String,
  onPrivacyModeChange: (String) -> Unit,
  customScheduleIso: String?,
  onCustomScheduleIsoChange: (String) -> Unit,
  showStaggerOption: Boolean = false,
  staggerHours: Int = 24,
  onStaggerHoursChange: (Int) -> Unit = {},
) {
  val (defaultDateMillis, defaultHour, defaultMin) =
    remember { YouTubeClient.defaultScheduleDateAndTime() }
  var selectedDateMillis by remember { mutableLongStateOf(defaultDateMillis) }
  var selectedHour by remember { mutableIntStateOf(defaultHour) }
  var selectedMin by remember { mutableIntStateOf(defaultMin) }
  var showDatePicker by remember { mutableStateOf(false) }
  var showTimePicker by remember { mutableStateOf(false) }
  var scheduleWarning by remember { mutableStateOf("") }

  fun updateSchedule(dateMillis: Long, hour: Int, min: Int) {
    selectedDateMillis = dateMillis
    selectedHour = hour
    selectedMin = min
    runCatching {
      YouTubeClient.computeCustomPublishAtIso(dateMillis, hour, min)
    }.onSuccess { iso ->
      scheduleWarning = ""
      onCustomScheduleIsoChange(iso)
    }.onFailure { err ->
      scheduleWarning = err.message ?: "Pick a future date & time."
    }
  }

  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text("Visibility & Schedule", style = MaterialTheme.typography.labelMedium)
    Row(
      modifier = Modifier.horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      val options =
        listOf(
          "private" to "Private",
          "unlisted" to "Unlisted",
          "public" to "Public",
          "scheduled" to "Peak IST",
          "custom_schedule" to "Schedule",
        )
      options.forEach { (id, label) ->
        FilterChip(
          selected = privacyMode == id,
          onClick = {
            if (id == "custom_schedule" && customScheduleIso.isNullOrBlank()) {
              updateSchedule(selectedDateMillis, selectedHour, selectedMin)
            }
            onPrivacyModeChange(id)
          },
          label = { Text(label) },
        )
      }
    }

    if (privacyMode == "custom_schedule") {
      val label = YouTubeClient.formatLocalScheduleLabel(customScheduleIso)
      StatusPill(text = "Scheduled: $label", positive = scheduleWarning.isEmpty() && !customScheduleIso.isNullOrBlank())
      if (scheduleWarning.isNotEmpty()) {
        Text(
          scheduleWarning,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error,
        )
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedButton(
          onClick = { showDatePicker = true },
          modifier = Modifier.weight(1f),
        ) {
          Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Pick Date")
        }
        OutlinedButton(
          onClick = { showTimePicker = true },
          modifier = Modifier.weight(1f),
        ) {
          Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Pick Time")
        }
      }
    }

    if (showStaggerOption && (privacyMode == "scheduled" || privacyMode == "custom_schedule")) {
      Text("Multi-Video Spacing", style = MaterialTheme.typography.labelSmall)
      Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        listOf(
          0 to "Same time",
          3 to "+3h apart",
          6 to "+6h apart",
          24 to "+24h daily",
        ).forEach { (hrs, label) ->
          FilterChip(
            selected = staggerHours == hrs,
            onClick = { onStaggerHoursChange(hrs) },
            label = { Text(label) },
          )
        }
      }
    }
  }

  if (showDatePicker) {
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = selectedDateMillis)
    DatePickerDialog(
      onDismissRequest = { showDatePicker = false },
      confirmButton = {
        TextButton(
          onClick = {
            showDatePicker = false
            val picked = datePickerState.selectedDateMillis ?: selectedDateMillis
            updateSchedule(picked, selectedHour, selectedMin)
          },
        ) {
          Text("OK")
        }
      },
      dismissButton = {
        TextButton(onClick = { showDatePicker = false }) { Text("Cancel") }
      },
    ) {
      DatePicker(state = datePickerState)
    }
  }

  if (showTimePicker) {
    val timePickerState =
      rememberTimePickerState(
        initialHour = selectedHour,
        initialMinute = selectedMin,
        is24Hour = false,
      )
    AlertDialog(
      onDismissRequest = { showTimePicker = false },
      title = { Text("Pick Publish Time") },
      text = {
        TimePicker(state = timePickerState)
      },
      confirmButton = {
        TextButton(
          onClick = {
            showTimePicker = false
            updateSchedule(selectedDateMillis, timePickerState.hour, timePickerState.minute)
          },
        ) {
          Text("OK")
        }
      },
      dismissButton = {
        TextButton(onClick = { showTimePicker = false }) { Text("Cancel") }
      },
    )
  }
}

@Composable
fun UploadDestinationsRow(
  ytAuthorized: Boolean,
  uploadYt: Boolean,
  onUploadYtChange: (Boolean) -> Unit,
  fbConfigured: Boolean,
  uploadFb: Boolean,
  onUploadFbChange: (Boolean) -> Unit,
  igConfigured: Boolean,
  uploadIg: Boolean,
  onUploadIgChange: (Boolean) -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Text("Auto-Upload Destinations", style = MaterialTheme.typography.labelMedium)
    Row(
      modifier = Modifier.horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      FilterChip(
        selected = uploadYt && ytAuthorized,
        enabled = ytAuthorized,
        onClick = { onUploadYtChange(!uploadYt) },
        label = { Text(if (ytAuthorized) "YouTube" else "YouTube (Setup)") },
      )
      FilterChip(
        selected = uploadFb && fbConfigured,
        enabled = fbConfigured,
        onClick = { onUploadFbChange(!uploadFb) },
        label = { Text(if (fbConfigured) "Facebook" else "Facebook (Setup)") },
      )
      FilterChip(
        selected = uploadIg && igConfigured,
        enabled = igConfigured,
        onClick = { onUploadIgChange(!uploadIg) },
        label = { Text(if (igConfigured) "Instagram" else "Instagram (Setup)") },
      )
    }
  }
}
