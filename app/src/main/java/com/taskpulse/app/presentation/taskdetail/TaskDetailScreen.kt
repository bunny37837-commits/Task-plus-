package com.taskpulse.app.presentation.taskdetail

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.taskpulse.app.domain.model.*
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.taskpulse.app.domain.model.Task
import com.taskpulse.app.domain.usecase.GetTaskByIdUseCase
import com.taskpulse.app.presentation.components.GradientButton
import com.taskpulse.app.presentation.components.toColor
import com.taskpulse.app.presentation.ui.theme.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import javax.inject.Inject

@HiltViewModel
class TaskDetailViewModel @Inject constructor(
    private val repo: com.taskpulse.app.domain.repository.TaskRepository,
    private val actions: com.taskpulse.app.domain.usecase.ReminderActions,
) : ViewModel() {
    fun observe(id: Long) = repo.getAllTasks().map { rows -> rows.firstOrNull { it.id == id } to true }
    fun complete(t: Task) = viewModelScope.launch { actions.complete(t.id, t.revision) }
    fun retry(t: Task) = viewModelScope.launch { actions.retry(t) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskDetailScreen(
    taskId: Long,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    viewModel: TaskDetailViewModel = hiltViewModel(),
) {
    val state by remember(taskId) { viewModel.observe(taskId) }
        .collectAsStateWithLifecycle(initialValue = Pair<Task?, Boolean>(null, false))
    val task = state.first

    Column(
        modifier = Modifier.fillMaxSize().background(Background)
            .statusBarsPadding().navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = TextPrimary)
            }
            Text("Task Detail", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            IconButton(onClick = onEdit, enabled = task != null) {
                Icon(Icons.Default.Edit, "Edit", tint = PrimaryPurple)
            }
        }

        task?.let { t ->
            Column(modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // Priority bar
                Box(
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp))
                        .background(t.priority.toColor())
                )

                Text(t.title, style = MaterialTheme.typography.displayLarge.copy(fontSize = 26.sp), color = TextPrimary)

                if (t.description.isNotBlank()) {
                    Text(t.description, color = TextSecondary, lineHeight = 22.sp)
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, BorderColor),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        DetailRow("Priority", t.priority.label)
                        DetailRow("Status", t.status.name.lowercase().replaceFirstChar { it.uppercase() })
                        DetailRow("Scheduled", t.scheduledDateTime.format(DateTimeFormatter.ofPattern("MMM d, yyyy 'at' h:mm a")))
                        DetailRow("Recurrence", t.recurrence.label)
                        t.snoozedUntil?.let { DetailRow("Snoozed until", it.toString().replace('T', ' ').take(16)) }
                        t.completedAt?.let { DetailRow("Completed", it.toString().replace('T', ' ').take(16)) }
                        if (t.recurrence == RecurrenceType.CUSTOM) DetailRow("Days",
                            t.recurrenceDays.sorted().joinToString { java.time.DayOfWeek.of(it).name.take(3) })
                        t.recurrenceEndDate?.let { DetailRow("Repeat until", it.toString()) }
                        if (t.active && t.needsAlarm) TextButton(onClick = { viewModel.retry(t) }) { Text("Retry alarm") }
                        if (t.active || t.status == TaskStatus.MISSED) Button(onClick = { viewModel.complete(t) }) { Text("Complete") }
                        t.category?.let { DetailRow("Category", it.name) }
                    }
                }
            }
        } ?: run {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (state.second) Text("Task no longer available", color = TextPrimary) else CircularProgressIndicator(color = PrimaryPurple)
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, fontSize = 13.sp, color = TextSecondary)
        Text(value, fontSize = 13.sp, color = TextPrimary, fontWeight = FontWeight.Medium)
    }
}
