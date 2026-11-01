package ru.nasmenu.core

import java.time.LocalDateTime
import java.time.ZoneId

/** Источник времени. Все регионы сервиса живут по МСК, поэтому работаем с местным временем Москвы. */
fun interface Clock {
    fun now(): LocalDateTime
}

object MoscowClock : Clock {
    val ZONE: ZoneId = ZoneId.of("Europe/Moscow")
    override fun now(): LocalDateTime = LocalDateTime.now(ZONE).withNano(0)
}

/** Управляемые часы для тестов и демо. */
class FixedClock(private var current: LocalDateTime) : Clock {
    override fun now(): LocalDateTime = current
    fun set(value: LocalDateTime) { current = value }
    fun advanceMinutes(minutes: Long) { current = current.plusMinutes(minutes) }
}
