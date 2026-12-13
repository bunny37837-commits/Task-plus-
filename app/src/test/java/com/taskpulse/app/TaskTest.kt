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

class ReliabilityTest {
    private val now = LocalDateTime.parse("2026-12-13T09:37")
    private fun draft(text: String) = com.taskpulse.app.ai.HeuristicAiTaskParser().parseAt(text, now)

    @Test fun naturalTimes() {
        assertEquals("11:37", draft("Call Dad in 2 hours").time.toString())
        assertEquals("2027-02-01", draft("Pay on 2027-02-01 at 18:00").date.toString())
        assertEquals("Eat 2 eggs", draft("Eat 2 eggs tomorrow at 8am").title)
        assertEquals(Priority.MEDIUM, draft("Follow up tomorrow at 5pm").priority)
        assertEquals("Check", draft("Check every weekday at 9am").title)
    }
    @Test fun mondayMeansMonday() {
        val d = draft("Take medicine every Monday at 9am")
        assertEquals(RecurrenceType.WEEKLY, d.recurrence)
        assertEquals("2026-12-14", d.date.toString())
        assertEquals(d.date, draft("Check every weekday at 9am").date)
    }
    @Test fun invalidInputsNeedCorrection() {
        listOf("Pay 31/02/2027 at 10am", "Call at 25:00 tomorrow", "Meet at 13pm", "Pay 1/4 at 9am",
            "Check email", "Meet tomorrow at 11:78").forEach {
            assertTrue(it, runCatching { draft(it) }.isFailure)
        }
    }
    @Test fun monthAnchorAndProjection() {
        val jan = Task(title="Rent",scheduledDateTime=LocalDateTime.parse("2027-01-31T09:00"),recurrence=RecurrenceType.MONTHLY)
        val feb = jan.advanceTo(jan.nextRecurringOccurrence(jan.scheduledDateTime)!!)
        assertEquals(28, feb.scheduledDateTime.dayOfMonth)
        assertEquals(31, feb.nextRecurringOccurrence(feb.scheduledDateTime)!!.dayOfMonth)
        assertNull(feb.project(java.time.LocalDate.parse("2027-03-28")))
        assertNotNull(feb.project(java.time.LocalDate.parse("2027-03-31")))
    }
    @Test fun midnightCompletion() {
        val t = Task(title="Call", scheduledDateTime=now.minusDays(1), snoozedUntil=now)
        val d = t.finished(TaskStatus.COMPLETED, now.plusMinutes(1))
        assertEquals(now, d.trigger)
        assertEquals(now.plusMinutes(1), d.displayTime)
    }

    private var current: Task? = Task(id=42,title="Daily",scheduledDateTime=LocalDateTime.now().minusMinutes(10),
        recurrence=RecurrenceType.DAILY)
    private val history = mutableListOf<Task>()
    private val repoType = com.taskpulse.app.domain.repository.TaskRepository::class.java
    private val repo = java.lang.reflect.Proxy.newProxyInstance(repoType.classLoader, arrayOf(repoType)) { _, method, args ->
        when (method.name) {
            "getTaskById" -> current
            "replace" -> {
                check(current?.revision == (args[0] as Task).revision)
                current = args[1] as Task?
                history.addAll((args[2] as List<*>).filterIsInstance<Task>())
                true
            }
            "alarmState" -> { current = current?.copy(needsAlarm=args[1] as Boolean); Unit }
            else -> error(method.name)
        }
    } as com.taskpulse.app.domain.repository.TaskRepository
    private var working = true
    private var showing = false
    private val actions = com.taskpulse.app.domain.usecase.ReminderActions(repo,
        object: com.taskpulse.app.domain.usecase.AlarmPort {
            override fun schedule(task: Task) = working
            override fun scheduleOrReport(task: Task) = working
            override fun cancel(task: Task) {}
            override fun isShowing(task: Task) = showing
        })

    @Test fun staleButtonsCannotChangeTomorrow() = kotlinx.coroutines.runBlocking {
        val t = current!!
        actions.complete(t.id, t.revision)
        actions.complete(t.id, t.revision)
        actions.snooze(t.id, t.revision, 10)
        actions.deliver(t.id, t.revision) { fail("Old alarm displayed") }
        assertEquals(1, history.size)
        assertEquals(t.trigger.plusDays(1), current!!.trigger)
    }
    @Test fun failedSnoozeCanBeRetried() = kotlinx.coroutines.runBlocking {
        val t = current!!
        working = false
        actions.snooze(t.id,t.revision,30)
        assertTrue(current!!.needsAlarm)
        working = true
        actions.retry(current!!)
        assertFalse(current!!.needsAlarm)
        actions.complete(t.id,t.revision)
        assertEquals(TaskStatus.SNOOZED,current!!.status)
    }
    @Test fun queueAndCatchUp() = kotlinx.coroutines.runBlocking {
        val t = current!!.copy(scheduledDateTime=LocalDateTime.now().minusDays(3).minusMinutes(10))
        current = t
        showing = true
        actions.miss(t,LocalDateTime.now(),true)
        assertTrue(history.isEmpty())
        showing = false
        actions.miss(t,LocalDateTime.now(),true)
        assertEquals(4, history.size)
        assertTrue(history.all { it.status == TaskStatus.MISSED })
        assertTrue(current!!.trigger.isAfter(LocalDateTime.now()))
    }
    @Test fun skipAndDeleteAreDifferent() = kotlinx.coroutines.runBlocking {
        actions.delete(current!!,true)
        assertTrue(current!!.trigger.isAfter(LocalDateTime.now()))
        actions.delete(current!!,false)
        assertNull(current)
    }
}
