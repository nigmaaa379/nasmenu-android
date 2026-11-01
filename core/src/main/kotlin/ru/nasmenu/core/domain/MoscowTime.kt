package ru.nasmenu.core.domain

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** Сервис работает по московскому времени — все даты в интерфейсе показываются в нём. */
object MoscowTime {
    val zone: ZoneId = ZoneId.of("Europe/Moscow")

    fun date(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0): Instant =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant()

    fun zoned(instant: Instant): ZonedDateTime = instant.atZone(zone)

    /** Ближайший целый час не раньше чем через [plusHours] часов. */
    fun nextRoundHour(after: Instant, plusHours: Int): Instant {
        val shifted = after.plusSeconds(plusHours * 3600L)
        val floored = zoned(shifted).truncatedTo(ChronoUnit.HOURS).toInstant()
        return if (floored < shifted) floored.plusSeconds(3600) else floored
    }
}
