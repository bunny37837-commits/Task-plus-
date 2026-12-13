package com.taskpulse.app.domain.model


import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

data class Task(
    val id: Long = 0,
    val title: String,
    val description: String = "",
    val category: Category? = null,
    val priority: Priority = Priority.MEDIUM,
    val scheduledDateTime: LocalDateTime,
    val recurrence: RecurrenceType = RecurrenceType.NONE,
    val recurrenceDays: List<Int> = emptyList(), // 1=Mon..7=Sun
    val revision: String = java.util.UUID.randomUUID().toString(),
    val anchorDay: Int = 0,
    val needsAlarm: Boolean = true,
    val recurrenceEndDate: LocalDate? = null,
    val status: TaskStatus = TaskStatus.PENDING,
    val completedAt: LocalDateTime? = null,
    val snoozedUntil: LocalDateTime? = null,
    val reminderSound: String = "default",
    val vibrate: Boolean = true,
    val showOverlay: Boolean = true,
    val createdAt: LocalDateTime = LocalDateTime.now(),
)

data class Category(
    val id: Long = 0,
    val name: String,
    val colorHex: String,
    val iconName: String,
)

enum class Priority(val label: String, val colorHex: String) {
    LOW("Low", "#636E72"),
    MEDIUM("Medium", "#FDCB6E"),
    HIGH("High", "#E17055"),
    CRITICAL("Critical", "#D63031");
}

enum class TaskStatus {
    PENDING, COMPLETED, MISSED, SNOOZED, CANCELLED
}

enum class RecurrenceType(val label: String) {
    NONE("None"),
    DAILY("Daily"),
    WEEKDAYS("Weekdays"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    CUSTOM("Custom"),
}

fun Task.nextRecurringOccurrence(referenceTime: LocalDateTime = LocalDateTime.now()): LocalDateTime? {
    if (recurrence == RecurrenceType.NONE) return null

    var next = scheduledDateTime
    if (recurrence == RecurrenceType.CUSTOM && recurrenceDays.none { it in 1..7 }) return null
    do {
        next = when (recurrence) {
            RecurrenceType.DAILY -> next.plusDays(1)
            RecurrenceType.WEEKDAYS -> next.nextWeekday()
            RecurrenceType.WEEKLY -> next.plusWeeks(1)
            RecurrenceType.MONTHLY -> next.plusMonths(1).let {
                val day = anchorDay.takeIf { d -> d in 1..31 } ?: scheduledDateTime.dayOfMonth
                it.withDayOfMonth(minOf(day, it.toLocalDate().lengthOfMonth()))
            }
            RecurrenceType.CUSTOM -> generateSequence(next.plusDays(1)) { it.plusDays(1) }
                .first { it.dayOfWeek.value in recurrenceDays }
            RecurrenceType.NONE -> return null
        }
    } while (!next.isAfter(referenceTime))

    return if (recurrenceEndDate != null && next.toLocalDate().isAfter(recurrenceEndDate)) {
        null
    } else {
        next
    }
}

private fun LocalDateTime.nextWeekday(): LocalDateTime {
    var candidate = plusDays(1)
    while (candidate.dayOfWeek == DayOfWeek.SATURDAY || candidate.dayOfWeek == DayOfWeek.SUNDAY) {
        candidate = candidate.plusDays(1)
    }
    return candidate
}

val Task.active get() = status == TaskStatus.PENDING || status == TaskStatus.SNOOZED
val Task.trigger get() = snoozedUntil ?: scheduledDateTime
val Task.displayTime get() = completedAt ?: trigger

fun Task.advanceTo(next: LocalDateTime) = copy(
    scheduledDateTime = next, status = TaskStatus.PENDING, completedAt = null,
    anchorDay = anchorDay.takeIf { it > 0 } ?: scheduledDateTime.dayOfMonth,
    snoozedUntil = null, revision = java.util.UUID.randomUUID().toString(), needsAlarm = true
)

fun Task.project(date: LocalDate): Task? {
    if (displayTime.toLocalDate() == date) return this
    if (!active || !date.isAfter(trigger.toLocalDate())) return null
    val next = nextRecurringOccurrence(date.atStartOfDay().minusNanos(1)) ?: return null
    return if (next.toLocalDate() == date) copy(scheduledDateTime = next, snoozedUntil = null,
        status = TaskStatus.PENDING, needsAlarm = false) else null
}

fun Task.finished(result: TaskStatus, at: LocalDateTime? = null) = copy(
    scheduledDateTime = trigger, snoozedUntil = null, status = result, completedAt = at,
    revision = java.util.UUID.randomUUID().toString(), needsAlarm = false,
    recurrence = RecurrenceType.NONE, recurrenceDays = emptyList(), recurrenceEndDate = null
)
