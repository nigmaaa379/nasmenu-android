package ru.nasmenu.core.domain

import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Форматирование для интерфейса: деньги, склонения, даты по Москве. */
object Format {
    const val NBSP = "\u00A0"

    fun money(rubles: Int): String = grouped(rubles) + NBSP + "₽"

    fun grouped(value: Int): String {
        val digits = abs(value.toLong()).toString()
        val groups = digits.reversed().chunked(3).map { it.reversed() }.reversed()
        return (if (value < 0) "−" else "") + groups.joinToString(NBSP)
    }

    fun plural(count: Int, one: String, few: String, many: String): String {
        val n = abs(count) % 100
        if (n in 11..14) return many
        return when (n % 10) {
            1 -> one
            2, 3, 4 -> few
            else -> many
        }
    }

    fun count(count: Int, one: String, few: String, many: String): String = "$count$NBSP${plural(count, one, few, many)}"

    fun hours(hours: Double): String = decimal(hours) + NBSP + "ч"

    fun minutes(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        if (h == 0) return count(m, "минуту", "минуты", "минут")
        if (m == 0) return count(h, "час", "часа", "часов")
        return "$h${NBSP}ч $m${NBSP}мин"
    }

    fun decimal(value: Double, digits: Int = 1): String {
        val factor = 10.0.pow(digits)
        val rounded = (value * factor).roundToLong() / factor
        if (rounded == Math.rint(rounded)) return rounded.toLong().toString()
        return String.format(java.util.Locale.US, "%.${digits}f", rounded).replace(".", ",")
    }

    fun rating(rating: Double?, count: Int): String {
        if (rating == null || count <= 0) return "Новый"
        return "${decimal(rating)} · ${count(count, "оценка", "оценки", "оценок")}"
    }

    fun distance(meters: Double): String {
        if (meters < 1000) return "${meters.roundToInt()}${NBSP}м"
        return decimal(meters / 1000) + NBSP + "км"
    }

    private val monthsGenitive = listOf(
        "января", "февраля", "марта", "апреля", "мая", "июня", "июля",
        "августа", "сентября", "октября", "ноября", "декабря",
    )
    private val weekdaysShort = listOf("пн", "вт", "ср", "чт", "пт", "сб", "вс")

    fun time(date: Instant): String {
        val z = MoscowTime.zoned(date)
        return "%02d:%02d".format(z.hour, z.minute)
    }

    fun dayMonth(date: Instant): String {
        val z = MoscowTime.zoned(date)
        return "${z.dayOfMonth}$NBSP${monthsGenitive[z.monthValue - 1]}"
    }

    fun day(date: Instant, now: Instant): String {
        val d = MoscowTime.zoned(date).toLocalDate()
        val n = MoscowTime.zoned(now).toLocalDate()
        return when (ChronoUnit.DAYS.between(n, d)) {
            0L -> "Сегодня"
            1L -> "Завтра"
            -1L -> "Вчера"
            else -> "${weekdaysShort[d.dayOfWeek.value - 1]}, ${dayMonth(date)}"
        }
    }

    fun shiftWhen(start: Instant, end: Instant, now: Instant): String = "${day(start, now)}, ${time(start)}–${time(end)}"

    fun dateTime(date: Instant): String = "${dayMonth(date)}, ${time(date)}"

    fun countdown(to: Instant, now: Instant): String {
        val minutes = ceil(Duration.between(now, to).toMillis() / 60_000.0).toInt()
        if (minutes <= 0) return "сейчас"
        if (minutes < 60) return "через $minutes${NBSP}мин"
        if (minutes < 24 * 60) {
            val h = minutes / 60
            val m = minutes % 60
            return if (m == 0) "через $h${NBSP}ч" else "через $h${NBSP}ч $m${NBSP}мин"
        }
        return "через " + count(minutes / (24 * 60), "день", "дня", "дней")
    }

    fun phone(phone: String): String {
        val d = phone.filter { it.isDigit() }
        if (d.length != 11) return phone
        return "+${d[0]} ${d.substring(1, 4)} ${d.substring(4, 7)}-${d.substring(7, 9)}-${d.substring(9, 11)}"
    }
}
