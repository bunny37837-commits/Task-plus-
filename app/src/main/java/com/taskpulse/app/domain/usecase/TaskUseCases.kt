package com.taskpulse.app.domain.usecase

import com.taskpulse.app.domain.model.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.util.UUID
import com.taskpulse.app.domain.model.TaskStatus
import com.taskpulse.app.domain.model.nextRecurringOccurrence
import com.taskpulse.app.domain.repository.TaskRepository
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.LocalDateTime
import javax.inject.Inject

class GetAllTasksUseCase @Inject constructor(private val repo: TaskRepository) {
    operator fun invoke(): Flow<List<Task>> = repo.getAllTasks()
}

class GetTasksForDateUseCase @Inject constructor(private val repo: TaskRepository) {
    operator fun invoke(date: LocalDate): Flow<List<Task>> = repo.getTasksForDate(date)
}

class GetUpcomingTasksUseCase @Inject constructor(private val repo: TaskRepository) {
    operator fun invoke(): Flow<List<Task>> = repo.getUpcomingTasks()
}

class GetTaskByIdUseCase @Inject constructor(private val repo: TaskRepository) {
    suspend operator fun invoke(id: Long): Task? = repo.getTaskById(id)
}

class GetMissedTasksUseCase @Inject constructor(private val repo: TaskRepository) {
    operator fun invoke(): Flow<List<Task>> = repo.getTasksByStatus(TaskStatus.MISSED)
}

class GetPendingTasksUseCase @Inject constructor(private val repo: TaskRepository) {
    operator fun invoke(): Flow<List<Task>> = repo.getPendingTasksForReschedule()
}

interface AlarmPort {
    fun schedule(task: Task): Boolean
    fun scheduleOrReport(task: Task): Boolean
    fun cancel(task: Task)
    fun isShowing(task: Task): Boolean
}

@javax.inject.Singleton
class ReminderActions @Inject constructor(
    private val repo: TaskRepository,
    private val scheduler: AlarmPort
) {
    private val lock = Mutex()
    private suspend fun register(task: Task, recover: Boolean = true): Boolean {
        if (!task.active || !task.trigger.isAfter(LocalDateTime.now())) return true
        val ok = if (recover) scheduler.scheduleOrReport(task) else scheduler.schedule(task)
        repo.alarmState(task, !ok)
        return ok
    }

    suspend fun retry(task: Task, recover: Boolean = true) = lock.withLock {
        val current = repo.getTaskById(task.id)
        current == null || current.revision != task.revision || register(current, recover)
    }

    suspend fun save(old: Task?, edited: Task): Pair<Task, Boolean> = lock.withLock {
        withContext(NonCancellable) {
            val fresh = edited.copy(revision = UUID.randomUUID().toString(), needsAlarm = edited.active)
            val saved = if (old == null) fresh.copy(id = repo.insertTask(fresh)) else {
                check(repo.replace(old, fresh)) { "Reminder changed. Reopen it to edit." }
                scheduler.cancel(old)
                fresh
            }
            saved to register(saved)
        }
    }

    suspend fun deliver(id: Long, revision: String, show: (Task) -> Unit) = lock.withLock {
        val task = repo.getTaskById(id) ?: return@withLock
        if (task.active && task.revision == revision && !task.trigger.isAfter(LocalDateTime.now())) show(task)
    }

    private suspend fun change(id: Long, revision: String, apply: (Task) -> Pair<Task?, List<Task>>) {
        lock.withLock {
            val current = repo.getTaskById(id) ?: return
            if (current.revision != revision) return
            val (next, history) = apply(current)
            if (next === current) return
            withContext(NonCancellable) {
                if (repo.replace(current, next, history)) {
                    scheduler.cancel(current)
                    if (next != null) register(next)
                }
            }
        }
    }

    suspend fun snooze(id: Long, revision: String, minutes: Int) = change(id, revision) { t ->
        if (!t.active || minutes !in 1..1440) t to emptyList()
        else t.copy(status = TaskStatus.SNOOZED, snoozedUntil = LocalDateTime.now().plusMinutes(minutes.toLong()),
            completedAt = null, revision = UUID.randomUUID().toString(), needsAlarm = true) to emptyList()
    }

    suspend fun complete(id: Long, revision: String) = change(id, revision) { t ->
        if (!t.active && t.status != TaskStatus.MISSED) return@change t to emptyList()
        val now = LocalDateTime.now()
        val done = t.finished(TaskStatus.COMPLETED, now)
        val next = t.nextRecurringOccurrence(now)
        if (next == null) done to emptyList()
        else t.advanceTo(next) to listOf(done.copy(id = 0))
    }

    suspend fun delete(t: Task, onlyThis: Boolean) = change(t.id, t.revision) { current ->
        val next = if (onlyThis) current.nextRecurringOccurrence() else null
        next?.let { current.advanceTo(it) } to emptyList()
    }

    suspend fun miss(t: Task, cutoff: LocalDateTime, repeat: Boolean) = change(t.id, t.revision) { current ->
        if (!current.active || current.trigger > cutoff || scheduler.isShowing(current)) return@change current to emptyList()
        if (!repeat) return@change current.copy(status = TaskStatus.MISSED, needsAlarm = false,
            revision = UUID.randomUUID().toString()) to emptyList()
        var cursor = current
        val history = mutableListOf<Task>()
        while (cursor.trigger <= cutoff) {
            val missed = cursor.finished(TaskStatus.MISSED)
            val next = cursor.nextRecurringOccurrence(cursor.scheduledDateTime) ?: return@change missed to history
            history.add(missed.copy(id = 0))
            cursor = cursor.advanceTo(next)
        }
        cursor to history
    }
}
