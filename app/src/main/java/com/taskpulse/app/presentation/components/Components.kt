package com.taskpulse.app.presentation.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.taskpulse.app.domain.model.Priority
import com.taskpulse.app.domain.model.*
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import com.taskpulse.app.presentation.ui.theme.*
import java.time.format.DateTimeFormatter

@Composable
fun GradientButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    gradient: Brush = Brush.horizontalGradient(listOf(PrimaryPurple, PrimaryGlow)),
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (enabled) gradient
                else Brush.horizontalGradient(listOf(TextMuted, TextMuted))
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
        )
    }
}

@Composable
fun PriorityChip(
    priority: Priority,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val color = priority.toColor()
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = if (selected) color.copy(alpha = 0.2f) else SurfaceElevated,
        border = if (selected) BorderStroke(1.5.dp, color) else BorderStroke(1.dp, BorderColor),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Text(
                text = priority.label,
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) color else TextSecondary,
            )
        }
    }
}

fun Priority.toColor() = when (this) {
    Priority.LOW -> PriorityLow
    Priority.MEDIUM -> PriorityMedium
    Priority.HIGH -> PriorityHigh
    Priority.CRITICAL -> PriorityCritical
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskCard(
    task: Task,
    onComplete: () -> Unit,
    onDelete: (Boolean) -> Unit,
    onRetry: () -> Unit,
    projected: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val priorityColor = task.priority.toColor()
    val timeFormatter = DateTimeFormatter.ofPattern("h:mm a")
    val dateFormatter = DateTimeFormatter.ofPattern("MMM d")

    var confirming by remember(task.revision) { mutableStateOf(false) }
    val repeating = task.recurrence != RecurrenceType.NONE
    val canComplete = !projected && (task.active || task.status == TaskStatus.MISSED)
    val snackbar = LocalUndo.current
    val scope = LocalUndoScope.current
    fun requestDelete(only: Boolean) {
        confirming = false
        scope.launch {
            val result = snackbar.showSnackbar(if (only) "Skipping this occurrence" else "Deleting " + task.title.take(30),
                actionLabel = "Undo", duration = SnackbarDuration.Short)
            if (result != SnackbarResult.ActionPerformed) onDelete(only)
        }
    }
    if (confirming) AlertDialog(
        onDismissRequest = { confirming = false },
        title = { Text(if (repeating) "Remove reminder?" else "Delete task?") },
        text = { Column {
            Text(task.title)
            if (repeating) TextButton(onClick = { requestDelete(true) }) { Text("Skip this occurrence only") }
        } },
        confirmButton = { TextButton(onClick = { requestDelete(false) }) {
            Text(if (repeating) "Delete series" else "Delete") } },
        dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } }
    )
    val latestComplete by rememberUpdatedState(onComplete)
    val latestDelete by rememberUpdatedState({ confirming = true })
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.EndToStart -> latestDelete()
                SwipeToDismissBoxValue.StartToEnd -> latestComplete()
                else -> Unit
            }
            false
        }
    )

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = canComplete,
        enableDismissFromEndToStart = !projected,
        backgroundContent = {
            val direction = dismissState.dismissDirection
            val isCompleteSwipe = direction == SwipeToDismissBoxValue.StartToEnd
            val isDeleteSwipe = direction == SwipeToDismissBoxValue.EndToStart

            val bgColor by animateColorAsState(
                targetValue = when {
                    isCompleteSwipe -> Success.copy(alpha = 0.18f)
                    isDeleteSwipe -> Danger.copy(alpha = 0.18f)
                    else -> SurfaceCard
                },
                label = "task_swipe_bg"
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(16.dp))
                    .background(bgColor),
                contentAlignment = when {
                    isCompleteSwipe -> Alignment.CenterStart
                    isDeleteSwipe -> Alignment.CenterEnd
                    else -> Alignment.Center
                },
            ) {
                if (isCompleteSwipe || isDeleteSwipe) {
                    Icon(
                        imageVector = if (isCompleteSwipe) Icons.Default.Check else Icons.Default.Delete,
                        contentDescription = null,
                        tint = if (isCompleteSwipe) Success else Danger,
                        modifier = Modifier.padding(horizontal = 20.dp),
                    )
                }
            }
        },
        modifier = modifier,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick),
            shape = RoundedCornerShape(16.dp),
            color = SurfaceCard,
            border = BorderStroke(1.dp, BorderColor),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(4.dp)
                        .fillMaxHeight()
                        .background(
                            color = priorityColor,
                            shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp),
                        ),
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 14.dp, top = 14.dp, bottom = 14.dp, end = 8.dp),
                ) {
                    Text(if (projected) "Projected · open series" else task.status.name.lowercase().replaceFirstChar { it.uppercase() },
                        color = TextSecondary, fontSize = 12.sp)
                    if (task.active && task.needsAlarm && !projected) {
                        TextButton(onClick = onRetry) { Text("Alarm pending · Retry") }
                    }
                    task.category?.let { cat ->
                        val catColor = remember(cat.colorHex) {
                            runCatching { Color(android.graphics.Color.parseColor(cat.colorHex)) }
                                .getOrDefault(PrimaryPurple)
                        }

                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = catColor.copy(alpha = 0.15f),
                            modifier = Modifier.padding(bottom = 8.dp),
                        ) {
                            Text(
                                text = cat.name,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = catColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }

                    Text(
                        text = task.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                    )

                    Spacer(Modifier.height(4.dp))

                    Text(
                        text = "${task.displayTime.format(timeFormatter)} · ${task.displayTime.format(dateFormatter)}",
                        fontSize = 12.sp,
                        color = TextSecondary,
                    )
                }

                if (canComplete) IconButton(onClick = onComplete) {
                    Icon(Icons.Default.Check, "Complete task", tint = PrimaryPurple)
                }
                if (!projected) IconButton(
                    onClick = { confirming = true },
                    modifier = Modifier.padding(end = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete task",
                        tint = Danger,
                    )
                }
            }
        }
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = TextMuted,
        modifier = modifier.padding(horizontal = 4.dp, vertical = 8.dp),
    )
}

@Composable
fun EmptyState(message: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(48.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("🎉", fontSize = 48.sp)
            Spacer(Modifier.height(12.dp))
            Text(message, color = TextSecondary, fontSize = 15.sp)
        }
    }
}

val LocalUndo = staticCompositionLocalOf<SnackbarHostState> { error("Missing undo host") }
val LocalUndoScope = staticCompositionLocalOf<kotlinx.coroutines.CoroutineScope> { error("Missing undo scope") }
