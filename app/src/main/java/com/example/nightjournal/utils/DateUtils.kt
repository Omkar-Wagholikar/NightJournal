package com.example.nightjournal.utils

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter

object DateUtils {

    private val dateFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    private val dateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE_TIME
    private val displayMonthFormatter = DateTimeFormatter.ofPattern("MMMM yyyy")
    private val displayTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")
    private val displayEntryDateFormatter = DateTimeFormatter.ofPattern("MMM d")

    fun todayString(): String = LocalDate.now().format(dateFormatter)
    fun nowString(): String = LocalDateTime.now().format(dateTimeFormatter)

    fun formatMonthYear(yearMonth: YearMonth): String =
        yearMonth.atDay(1).format(displayMonthFormatter)

    fun formatEntryMeta(dateStr: String, createdAtStr: String): String {
        return try {
            val date = LocalDate.parse(dateStr, dateFormatter)
            val today = LocalDate.now()
            val dateLabel = when {
                date == today -> "Today"
                date == today.minusDays(1) -> "Yesterday"
                else -> date.format(displayEntryDateFormatter)
            }
            val time = LocalDateTime.parse(createdAtStr, dateTimeFormatter)
                .format(displayTimeFormatter)
            "$dateLabel · $time"
        } catch (e: Exception) {
            dateStr
        }
    }

    /** Returns all (dayOfMonth, date) pairs to fill a calendar grid
     *  including leading/trailing nulls for alignment. */
    fun calendarDaysForMonth(yearMonth: YearMonth): List<LocalDate?> {
        val firstDay = yearMonth.atDay(1)
        val leadingBlanks = firstDay.dayOfWeek.value % 7  // Sunday = 0
        val days = mutableListOf<LocalDate?>()
        repeat(leadingBlanks) { days.add(null) }
        for (day in 1..yearMonth.lengthOfMonth()) {
            days.add(yearMonth.atDay(day))
        }
        return days
    }
}
