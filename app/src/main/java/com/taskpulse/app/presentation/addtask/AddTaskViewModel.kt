package com.taskpulse.app.presentation.addtask

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskpulse.app.data.datastore.AppDataStore
import com.taskpulse.app.domain.model.*
import com.taskpulse.app.domain.usecase.*
import com.taskpulse.app.worker.ExactAlarmScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import javax.inject.Inject

data class AddTaskUiState(
    private val suggested: LocalDateTime = LocalDateTime.now().plusMinutes(5).withSecond(0).withNano(0),
    val recurrenceDays: List<Int> = emptyList(),
    val sound: String = "default",
    val title: String = "",
    val description: String = "",
    val selectedCategory: Category? = null,
    val priority: Priority = Priority.MEDIUM,
    val date: LocalDate = suggested.toLocalDate(),
    val time: LocalTime = suggested.toLocalTime(),
    val recurrence: RecurrenceType = RecurrenceType.NONE,
    val vibrate: Boolean = true,
    val showOverlay: Boolean = true,
    val categories: List<Category> = emptyList(),
    val isLoading: Boolean = false,
    val saved: Boolean = false,
    val error: String? = null,
)

@HiltViewModel
class AddTaskViewModel @Inject constructor(
    private val createTaskUseCase: CreateTaskUseCase,
    private val updateTaskUseCase: UpdateTaskUseCase,
    private val getTaskByIdUseCase: GetTaskByIdUseCase,
    private val categoryRepository: com.taskpulse.app.domain.repository.CategoryRepository,
    private val alarmScheduler: ExactAlarmScheduler,
    private val appDataStore: AppDataStore,
) : ViewModel() {
    private val tag = "AddTaskViewModel"

    private val _state = MutableStateFlow(AddTaskUiState())
    val state: StateFlow<AddTaskUiState> = _state.asStateFlow()
    val uiState: StateFlow<AddTaskUiState> = state
    private var editingTaskId: Long? = null

    init {
        loadCategories()
        loadReminderDefaults()
    }

    private fun loadCategories() = viewModelScope.launch {
        categoryRepository.getAllCategories().collect { cats ->
            _state.update { it.copy(categories = cats) }
        }
    }

    private fun loadReminderDefaults() {
        viewModelScope.launch {
            appDataStore.defaultVibrateFlow.collect { defaultVibrate ->
                if (editingTaskId == null) {
                    _state.update { it.copy(vibrate = defaultVibrate) }
                }
            }
        }
        viewModelScope.launch {
            appDataStore.defaultShowOverlayFlow.collect { defaultOverlay ->
                if (editingTaskId == null) {
                    _state.update { it.copy(showOverlay = defaultOverlay) }
                }
            }
        }
    }

    fun loadTask(id: Long) = viewModelScope.launch {
        val task = getTaskByIdUseCase(id) ?: return@launch
        editingTaskId = id
        _state.update {
            it.copy(
                title = task.title,
                description = task.description,
                selectedCategory = task.category,
                priority = task.priority,
                date = task.scheduledDateTime.toLocalDate(),
                time = task.scheduledDateTime.toLocalTime(),
                recurrence = task.recurrence,
                recurrenceDays = task.recurrenceDays,
                sound = task.reminderSound,
                vibrate = task.vibrate,
                showOverlay = task.showOverlay,
            )
        }
    }

    fun setSound(sound: String) = _state.update { it.copy(sound = sound) }
    fun toggleDay(day: Int) = _state.update {
        val days = it.recurrenceDays
        it.copy(recurrenceDays = if (day in days) days - day else days + day)
    }
    fun setTitle(v: String) = _state.update { it.copy(title = v, error = null) }
    fun setDescription(v: String) = _state.update { it.copy(description = v) }
    fun setCategory(v: Category?) = _state.update { it.copy(selectedCategory = v) }
    fun setPriority(v: Priority) = _state.update { it.copy(priority = v) }
    fun setDate(v: LocalDate) = _state.update { it.copy(date = v) }
    fun setTime(v: LocalTime) = _state.update { it.copy(time = v) }
    fun setRecurrence(v: RecurrenceType) = _state.update { it.copy(recurrence = v) }
    fun setVibrate(v: Boolean) = _state.update { it.copy(vibrate = v) }
    fun setShowOverlay(v: Boolean) = _state.update { it.copy(showOverlay = v) }
    fun clearError() = _state.update { it.copy(error = null) }

    fun save() = viewModelScope.launch {
        val s = _state.value
        if (s.title.isBlank()) {
            _state.update { it.copy(error = "Title cannot be empty") }
            return@launch
        }
        if (s.isLoading) return@launch
        if (s.recurrence == RecurrenceType.CUSTOM && s.recurrenceDays.isEmpty()) {
            _state.update { it.copy(error = "Select at least one repeat day") }
            return@launch
        }
        val firstDay = generateSequence(s.date) { it.plusDays(1) }.first {
            when (s.recurrence) {
                RecurrenceType.CUSTOM -> it.dayOfWeek.value in s.recurrenceDays
                RecurrenceType.WEEKDAYS -> it.dayOfWeek.value <= 5
                else -> true
            }
        }
        val scheduledDt = LocalDateTime.of(firstDay, s.time)
        if (scheduledDt.isBefore(LocalDateTime.now())) {
            _state.update { it.copy(error = "Please select a future date and time") }
            return@launch
        }
        _state.update { it.copy(isLoading = true, error = null) }
        try {
            val finalTask = if (editingTaskId != null) {
                val existing = getTaskByIdUseCase(editingTaskId!!)
                val updatedTask = checkNotNull(existing) { "Task no longer exists" }.copy(
                    status = TaskStatus.PENDING, completedAt = null, snoozedUntil = null,
                    title = s.title.trim(),
                    description = s.description.trim(),
                    category = s.selectedCategory,
                    priority = s.priority,
                    scheduledDateTime = scheduledDt,
                    recurrence = s.recurrence,
                    recurrenceDays = s.recurrenceDays,
                    reminderSound = s.sound,
                    vibrate = s.vibrate,
                    showOverlay = s.showOverlay,
                )
                updateTaskUseCase(updatedTask)
                alarmScheduler.cancel(editingTaskId!!)
                updatedTask
            } else {
                val task = Task(
                    id = 0L,
                    title = s.title.trim(),
                    description = s.description.trim(),
                    category = s.selectedCategory,
                    priority = s.priority,
                    scheduledDateTime = scheduledDt,
                    recurrence = s.recurrence,
                    recurrenceDays = s.recurrenceDays,
                    reminderSound = s.sound,
                    vibrate = s.vibrate,
                    showOverlay = s.showOverlay,
                )
                val newId = createTaskUseCase(task)
                editingTaskId = newId
                task.copy(id = newId)
            }

            Log.i(tag, "Scheduling reminder: taskId=${finalTask.id}, when=${finalTask.scheduledDateTime}")
            val scheduled = alarmScheduler.schedule(finalTask)
            if (scheduled) {
                _state.update { it.copy(isLoading = false, saved = true) }
            } else {
                _state.update {
                    it.copy(
                        isLoading = false,
                        error = "Task saved, but the reminder could not be scheduled. Enable Alarms & reminders in Android Settings and try again."
                    )
                }
            }
        } catch (e: Exception) {
            _state.update { it.copy(isLoading = false, error = "Failed: ${e.message}") }
        }
    }
}
