package com.taskpulse.app.presentation.aichat

import kotlinx.coroutines.flow.first
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.taskpulse.app.ai.AiConfigurationException
import com.taskpulse.app.ai.AiTaskParser
import com.taskpulse.app.ai.TaskDraft
import com.taskpulse.app.domain.model.Task
import com.taskpulse.app.worker.ExactAlarmScheduler
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import javax.inject.Inject

data class AiChatUiState(
    val message: String = "",
    val isLoading: Boolean = false,
    val draft: TaskDraft? = null,
    val feedback: String? = null,
    val error: String? = null,
)

@HiltViewModel
class AiChatViewModel @Inject constructor(
    private val parser: AiTaskParser,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AiChatUiState())
    val uiState: StateFlow<AiChatUiState> = _uiState.asStateFlow()

    fun setMessage(text: String) {
        _uiState.update { it.copy(message = text, draft = null, error = null, feedback = null) }
    }

    fun setError(message: String) {
        _uiState.update { it.copy(error = message, feedback = null) }
    }

    fun parseMessage() = viewModelScope.launch {
        val text = _uiState.value.message.trim()
        if (text.isBlank()) {
            _uiState.update { it.copy(error = "Type what you want to schedule first.") }
            return@launch
        }

        _uiState.update { it.copy(isLoading = true, draft = null, error = null, feedback = null) }
        parser.parse(text)
            .onSuccess { draft ->
                if (_uiState.value.message.trim() != text) {
                    _uiState.update { it.copy(isLoading = false) }
                    return@launch
                }
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        draft = draft,
                        feedback = if (draft.localFallback) (draft.notice ?: "Using local scheduling.") + " Review the draft."
                            else "Review and edit before saving.",
                    )
                }
            }
            .onFailure { e ->
                val message = when (e) {
                    is AiConfigurationException -> e.message
                    else -> e.message ?: "Could not understand request"
                }
                _uiState.update {
                    it.copy(isLoading = false, error = message)
                }
            }
    }

    fun clearDraft() {
        _uiState.update { it.copy(draft = null, error = null, feedback = null) }
    }

}
