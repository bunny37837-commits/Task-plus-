package com.taskpulse.app.ai

import com.taskpulse.app.domain.model.*
import java.time.*
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject

class HeuristicAiTaskParser @Inject constructor() : AiTaskParser {
    override suspend fun parse(message: String) = runCatching { parseAt(message, LocalDateTime.now()) }

    fun parseAt(message: String, now: LocalDateTime): TaskDraft {
        var text = message.trim().replace(Regex("""(?i)^(remind me to|remember to)\s+"""), "")
        fun take(pattern: String): String? {
            val hit = Regex(pattern, RegexOption.IGNORE_CASE).find(text) ?: return null
            text = text.replaceRange(hit.range, " ")
            return hit.value.lowercase()
        }
        val today = now.toLocalDate()
        val relative = take("""\bin\s+\d+\s*(?:hours?|hrs?|h|minutes?|mins?|m|days?)\b""")
        val dateToken = take("""\b(?:day after tomorrow|tomorrow|today|\d{4}-\d{1,2}-\d{1,2}|\d{1,2}/\d{1,2}(?:/\d{2,4})?)\b""")
        val named = take("""\b(?:every\s+|next\s+)?(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)\b""")
        val repeat = take("""\b(?:every weekday|weekdays|every week|weekly|every day|daily|every month|monthly)\b""")
        val recurrence = when {
            named?.startsWith("every") == true -> RecurrenceType.WEEKLY
            repeat == "weekdays" || repeat == "every weekday" -> RecurrenceType.WEEKDAYS
            repeat?.contains("month") == true -> RecurrenceType.MONTHLY
            repeat?.contains("week") == true -> RecurrenceType.WEEKLY
            repeat != null -> RecurrenceType.DAILY
            else -> RecurrenceType.NONE
        }
        val clock = take("""\b(?:at\s+)?(?:\d{1,2}(?::\d+)?\s*(?:am|pm)|\d{1,2}:\d+)\b""")
        val priority = when (take("""\b(?:critical|urgent|(?:high|low|medium)\s+priority)\b""")?.substringBefore(" ")) {
            "critical", "urgent" -> Priority.CRITICAL
            "high" -> Priority.HIGH
            "low" -> Priority.LOW
            else -> Priority.MEDIUM
        }
        require(!Regex("""(?i)\b(?:in\s+\d|at\s+\d|every\b|\d+[/-]\d+|next\s+week|noon|midnight)""").containsMatchIn(text)) {
            "Please specify one date and time, for example tomorrow at 9am."
        }
        val whenDue = if (relative != null) {
            require(clock == null && dateToken == null && named == null) { "Use either a duration or a date and time." }
            val amount = Regex("""\d+""").find(relative)!!.value.toLong()
            require(amount in 1..525600) { "Check the duration." }
            when {
                "day" in relative -> now.plusDays(amount)
                "h" in relative -> now.plusHours(amount)
                else -> now.plusMinutes(amount)
            }.withSecond(0).withNano(0)
        } else {
            require(clock != null) { "Include a time such as 9am or 18:30." }
            val nums = Regex("""\d+""").findAll(clock).map { it.value }.toList()
            var hour = nums.first().toInt()
            val minute = nums.getOrNull(1) ?: "00"
            require(minute.length == 2 && minute.toInt() < 60) { "Check the minutes." }
            if (clock.endsWith("m")) {
                require(hour in 1..12) { "Use 1–12 with am or pm." }
                hour = hour % 12 + if (clock.endsWith("pm")) 12 else 0
            }
            require(hour in 0..23) { "Check the hour." }
            val time = LocalTime.of(hour, minute.toInt())
            require(named == null || dateToken == null) { "Specify just one day." }
            var date = when (dateToken) {
                null, "today" -> today
                "tomorrow" -> today.plusDays(1)
                "day after tomorrow" -> today.plusDays(2)
                else -> try {
                    if ('/' in dateToken) {
                        val parts = dateToken.split('/').map { it.toInt() }
                        val year = parts.getOrNull(2)?.let { if (it < 100) 2000 + it else it } ?: today.year
                        LocalDate.of(year, parts[1], parts[0]).also {
                            require(parts.size == 3 || it >= today) { "That date has passed. Specify the year." }
                        }
                    } else LocalDate.parse(dateToken)
                } catch (_: DateTimeException) { error("Invalid date. Use DD/MM/YYYY or YYYY-MM-DD.") }
            }
            if (named != null) {
                val day = DayOfWeek.valueOf(named.substringAfterLast(' ').uppercase())
                date = today.with(TemporalAdjusters.nextOrSame(day))
                if (date == today && (!time.isAfter(now.toLocalTime()) || named.startsWith("next"))) date = date.plusWeeks(1)
            } else if (dateToken == null && !time.isAfter(now.toLocalTime())) {
                date = when (recurrence) {
                    RecurrenceType.MONTHLY -> today.plusMonths(1)
                    RecurrenceType.WEEKLY -> today.plusWeeks(1)
                    else -> today.plusDays(1)
                }
            }
            if (recurrence == RecurrenceType.WEEKDAYS) while (date.dayOfWeek.value > 5) date = date.plusDays(1)
            date.atTime(time)
        }
        val title = text.trim().replace(Regex("""\s+"""), " ").replace(Regex("""(?i)\s+(?:on|at)$"""), "")
        require(title.isNotBlank()) { "Include a reminder title." }
        return TaskDraft(localFallback = true, title = title.replaceFirstChar { it.uppercase() },
            date = whenDue.toLocalDate(), time = whenDue.toLocalTime(), recurrence = recurrence, priority = priority)
    }
}
