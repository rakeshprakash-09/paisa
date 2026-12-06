package com.paisa.app

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Review reminder schedule. No Android types, so test/Test.kt can check it. */
object Remind {
    const val OFF = 0; const val DAILY = 1; const val WEEKLY = 2; const val MONTHLY = 3

    /** The first reminder time after [now]. [min] = minutes after midnight, [dow] = 1 (Mon) to 7 (Sun), [dom] = 1 to 31 (a short month uses its last day). */
    fun next(now: LocalDateTime, freq: Int, min: Int, dow: Int, dom: Int): LocalDateTime {
        val t = LocalTime.of(min / 60, min % 60)
        fun at(d: LocalDate) = LocalDateTime.of(d, t)
        fun monthDay(d: LocalDate) = d.withDayOfMonth(minOf(dom, d.lengthOfMonth()))
        var d = now.toLocalDate()
        var r = when (freq) {
            WEEKLY -> at(d.plusDays(((dow - d.dayOfWeek.value + 7) % 7).toLong()))
            MONTHLY -> at(monthDay(d))
            else -> at(d)
        }
        if (r.isAfter(now)) return r
        d = when (freq) {
            WEEKLY -> r.toLocalDate().plusWeeks(1)
            MONTHLY -> monthDay(d.withDayOfMonth(1).plusMonths(1))
            else -> d.plusDays(1)
        }
        return at(d)
    }
}
