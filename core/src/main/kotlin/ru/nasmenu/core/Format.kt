package ru.nasmenu.core

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Форматирование для интерфейса: деньги, даты, часы — по-русски. */
object Format {
    private val WEEKDAYS = arrayOf("пн", "вт", "ср", "чт", "пт", "сб", "вс")
    private val DM: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM")
    private val DMY: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    private val HM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")
    private const val NBSP = '\u00A0'

    /** 12500 → «12 500 ₽» (неразрывные пробелы, чтобы сумма не переносилась). */
    fun money(value: Int): String {
        val digits = kotlin.math.abs(value).toString().reversed().chunked(3).joinToString("$NBSP").reversed()
        return (if (value < 0) "−" else "") + digits + "$NBSP₽"
    }

    fun weekday(dt: LocalDateTime): String = WEEKDAYS[dt.dayOfWeek.value - 1]

    fun date(dt: LocalDateTime): String = dt.format(DM)

    fun fullDate(dt: LocalDateTime): String = dt.format(DMY)

    fun time(dt: LocalDateTime): String = dt.format(HM)

    fun dateTime(dt: LocalDateTime): String = "${date(dt)} в ${time(dt)}"

    /** «15.07 (вт), 08:00–20:00». */
    fun range(start: LocalDateTime, end: LocalDateTime): String =
        "${date(start)} (${weekday(start)}), ${time(start)}–${time(end)}"

    /** 12.0 → «12 ч», 7.5 → «7,5 ч». */
    fun hours(value: Double): String {
        val text = if (value % 1.0 == 0.0) value.toLong().toString() else String.format(Locale.ROOT, "%.1f", value).replace('.', ',')
        return "$text${NBSP}ч"
    }

    /** 4.666 → «4,67». */
    fun rating(value: Double): String = String.format(Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.').replace('.', ',')

    /** Телефон +79781234567 → «+7 978 123-45-67». */
    fun phone(value: String): String {
        val d = value.filter { it.isDigit() }
        if (d.length != 11) return value
        return "+${d[0]} ${d.substring(1, 4)} ${d.substring(4, 7)}-${d.substring(7, 9)}-${d.substring(9)}"
    }

    /** Склонение: plural(5, "место", "места", "мест") → «мест». */
    fun plural(n: Int, one: String, few: String, many: String): String {
        val mod100 = kotlin.math.abs(n) % 100
        val mod10 = mod100 % 10
        return when {
            mod100 in 11..14 -> many
            mod10 == 1 -> one
            mod10 in 2..4 -> few
            else -> many
        }
    }
}
