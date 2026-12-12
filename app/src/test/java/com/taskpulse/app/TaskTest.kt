package com.taskpulse.app

import com.taskpulse.app.domain.model.*
import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class TaskTest {
    private val friday = LocalDateTime.of(2026, 12, 11, 18, 0)
    private val task = Task(title = "Check", scheduledDateTime = friday, recurrence = RecurrenceType.DAILY)

    @Test fun earlyCompletionAdvances() {
        assertEquals(friday.plusDays(1), task.nextRecurringOccurrence(friday.minusHours(2)))
    }

    @Test fun skipsMissedOccurrences() {
        assertEquals(friday.plusDays(5), task.nextRecurringOccurrence(friday.plusDays(4)))
    }

    @Test fun weekendSkipped() {
        assertEquals(friday.plusDays(3), task.copy(recurrence = RecurrenceType.WEEKDAYS).nextRecurringOccurrence(friday))
    }

    @Test fun customScheduleHonorsEndDate() {
        val custom = task.copy(recurrence = RecurrenceType.CUSTOM, recurrenceDays = listOf(1, 3),
            recurrenceEndDate = friday.plusDays(5).toLocalDate())
        assertEquals(friday.plusDays(3), custom.nextRecurringOccurrence(friday))
        assertEquals(friday.plusDays(5), custom.nextRecurringOccurrence(friday.plusDays(3)))
        assertNull(custom.nextRecurringOccurrence(friday.plusDays(5)))
    }

    @Test fun invalidDaysCannotLoop() {
        assertNull(task.copy(recurrence = RecurrenceType.CUSTOM, recurrenceDays = listOf(0, 8)).nextRecurringOccurrence(friday))
    }

    @Test fun oneOffNeverRepeats() {
        assertNull(task.copy(recurrence = RecurrenceType.NONE).nextRecurringOccurrence(friday.minusHours(1)))
    }
}
