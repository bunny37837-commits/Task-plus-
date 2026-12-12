package com.taskpulse.app.presentation.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskpulse.app.domain.model.Task
import com.taskpulse.app.domain.model.TaskStatus
import com.taskpulse.app.domain.usecase.*
import com.taskpulse.app.worker.ExactAlarmScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import javax.inject.Inject

enum class HomeFilter { ALL, TODAY, UPCOMING, DONE }

data class HomeUiState(
    val today: List<Task> = emptyList(),
    val tasks: List<Task> = emptyList(),
    val filter: HomeFilter = HomeFilter.TODAY,
    val isLoading: Boolean = true,
)

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val getAllTasksUseCase: GetAllTasksUseCase,
    private val getTasksForDateUseCase: GetTasksForDateUseCase,
    private val getUpcomingTasksUseCase: GetUpcomingTasksUseCase,
    private val completeTaskUseCase: CompleteTaskUseCase,
    private val deleteTaskUseCase: DeleteTaskUseCase,
    private val alarmScheduler: ExactAlarmScheduler,
) : ViewModel() {

    private val _filter = MutableStateFlow(HomeFilter.TODAY)
    private val clock = flow {
        while (true) {
            emit(java.time.LocalDateTime.now())
            kotlinx.coroutines.delay(1000L * (60 - java.time.LocalTime.now().second))
        }
    }
    val uiState = combine(getAllTasksUseCase(), _filter, clock) { tasks, filter, now ->
        val ordered = tasks.sortedBy { it.snoozedUntil ?: it.scheduledDateTime }
        val today = ordered.filter { (it.snoozedUntil ?: it.scheduledDateTime).toLocalDate() == now.toLocalDate() }
        val visible = when (filter) {
            HomeFilter.ALL -> ordered
            HomeFilter.TODAY -> today
            HomeFilter.UPCOMING -> ordered.filter {
                (it.status == TaskStatus.PENDING || it.status == TaskStatus.SNOOZED) &&
                    !(it.snoozedUntil ?: it.scheduledDateTime).isBefore(now)
            }
            HomeFilter.DONE -> ordered.filter { it.status == TaskStatus.COMPLETED }
        }
        HomeUiState(tasks = visible, today = today, filter = filter, isLoading = false)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeUiState())

    fun setFilter(filter: HomeFilter) { _filter.value = filter }

    fun completeTask(task: Task) = viewModelScope.launch {
        completeTaskUseCase(task.id)
    }

    fun deleteTask(task: Task) = viewModelScope.launch {
        deleteTaskUseCase(task)
    }
}
