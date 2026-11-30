package com.wmt.app.ui.messages

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

/**
 * The time beside a conversation in the list: the time today, the weekday within the
 * last week, the date otherwise. Always in the device's time zone.
 */
fun conversationTime(
    at: Instant,
    now: Instant = Instant.now(),
    zone: ZoneId = ZoneId.systemDefault(),
    locale: Locale = Locale.getDefault(),
): String {
    val day = at.atZone(zone).toLocalDate()
    val today = now.atZone(zone).toLocalDate()
    return when {
        day == today -> timeOfDay(at, zone, locale)
        day.isAfter(today.minusDays(WEEK_DAYS)) && !day.isAfter(today) ->
            day.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
        else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(locale).format(day)
    }
}

/** "9:15 AM", in the device's zone and locale. */
fun timeOfDay(at: Instant, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(at.atZone(zone))

/** The separator between days in a chat: "Today", "Yesterday", or the full date. */
fun daySeparator(
    day: LocalDate,
    today: LocalDate = LocalDate.now(),
    locale: Locale = Locale.getDefault(),
): String = when (day) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(day)
}

private const val WEEK_DAYS = 7L
