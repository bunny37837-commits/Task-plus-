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
    val history: Boolean = false,
    val end: LocalDate? = null,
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
    private val actions: ReminderActions,
    private val getTaskByIdUseCase: GetTaskByIdUseCase,
    private val categoryRepository: com.taskpulse.app.domain.repository.CategoryRepository,
    private val alarmScheduler: ExactAlarmScheduler,
    private val appDataStore: AppDataStore,
) : ViewModel() {
    private val tag = "AddTaskViewModel"

    private val _state = MutableStateFlow(AddTaskUiState())
    val state: StateFlow<AddTaskUiState> = _state.asStateFlow()
    val uiState: StateFlow<AddTaskUiState> = state
    private var original: Task? = null
    private var initialized = false

    fun initialize(id: Long?, day: Long?, draft: com.taskpulse.app.ai.TaskDraft?) {
        if (initialized) return
        initialized = true
        if (id != null) {
            _state.update { it.copy(isLoading = true) }
            loadTask(id)
        } else if (draft != null) {
            _state.update { it.copy(title = draft.title, date = draft.date, time = draft.time,
                description = draft.description, recurrence = draft.recurrence, priority = draft.priority) }
        } else if (day != null) setDate(LocalDate.ofEpochDay(day))
    }
    fun setEnd(v: LocalDate?) = _state.update { it.copy(end = v) }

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
                if (original == null) {
                    _state.update { it.copy(vibrate = defaultVibrate) }
                }
            }
        }
        viewModelScope.launch {
            appDataStore.defaultShowOverlayFlow.collect { defaultOverlay ->
                if (original == null) {
                    _state.update { it.copy(showOverlay = defaultOverlay) }
                }
            }
        }
    }

    fun loadTask(id: Long) = viewModelScope.launch {
        val task = getTaskByIdUseCase(id) ?: run {
            _state.update { it.copy(error = "Task no longer exists. Close this editor.") }
            return@launch
        }
        original = task
        _state.update {
            it.copy(
                title = task.title, history = task.status == TaskStatus.COMPLETED,
                isLoading = false, end = task.recurrenceEndDate,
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
        if (!s.history && s.recurrence != RecurrenceType.NONE && s.end != null && firstDay > s.end) {
            _state.update { it.copy(error = "End date must include the first reminder") }
            return@launch
        }
        if (!s.history && !scheduledDt.isAfter(LocalDateTime.now())) {
            _state.update { it.copy(error = "Please select a future date and time") }
            return@launch
        }
        _state.update { it.copy(isLoading = true, error = null) }
        try {
            val old = original
            val edited = if (s.history) checkNotNull(old).copy(title = s.title.trim(),
                description = s.description.trim(), priority = s.priority, category = s.selectedCategory)
            else Task(id = old?.id ?: 0, title = s.title.trim(), description = s.description.trim(),
                priority = s.priority, category = s.selectedCategory, scheduledDateTime = scheduledDt,
                recurrence = s.recurrence, recurrenceDays = s.recurrenceDays,
                anchorDay = if (old != null && old.scheduledDateTime.toLocalDate() == firstDay &&
                    old.recurrence == s.recurrence) old.anchorDay else firstDay.dayOfMonth,
                recurrenceEndDate = if (s.recurrence == RecurrenceType.NONE) null else s.end,
                vibrate = s.vibrate, showOverlay = s.showOverlay, reminderSound = s.sound,
                createdAt = old?.createdAt ?: LocalDateTime.now())
            val (saved, scheduled) = actions.save(old, edited)
            original = saved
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
