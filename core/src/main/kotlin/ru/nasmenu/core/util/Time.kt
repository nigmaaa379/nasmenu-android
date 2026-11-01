package ru.nasmenu.core.util

import java.time.LocalDateTime
import java.time.ZoneOffset

/** Местное время МСК ↔ секунды в базе. Смещение фиксированное, поэтому преобразование взаимно однозначно. */
fun LocalDateTime.toDb(): Long = toEpochSecond(ZoneOffset.UTC)

fun Long.toLocal(): LocalDateTime = LocalDateTime.ofEpochSecond(this, 0, ZoneOffset.UTC)

fun Long?.toLocalOrNull(): LocalDateTime? = this?.toLocal()
