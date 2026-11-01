package ru.nasmenu.core

import java.net.URLDecoder
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Period
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.ResolverStyle

/** Проверка и нормализация пользовательского ввода. Ошибки — [DomainError] с понятным текстом. */
object Validation {
    private val INN10 = intArrayOf(2, 4, 10, 3, 5, 9, 4, 6, 8)
    private val INN11 = intArrayOf(7, 2, 4, 10, 3, 5, 9, 4, 6, 8)
    private val INN12 = intArrayOf(3, 7, 2, 4, 10, 3, 5, 9, 4, 6, 8)

    private fun checkDigit(digits: String, weights: IntArray): Int =
        weights.indices.sumOf { (digits[it] - '0') * weights[it] } % 11 % 10

    /** ИНН по контрольным цифрам: 10 цифр — юрлицо, 12 — физлицо/ИП/самозанятый. */
    fun isValidInn(inn: String): Boolean {
        if (inn.isEmpty() || !inn.all { it in '0'..'9' }) return false
        return when (inn.length) {
            10 -> checkDigit(inn, INN10) == inn[9] - '0'
            12 -> checkDigit(inn, INN11) == inn[10] - '0' && checkDigit(inn, INN12) == inn[11] - '0'
            else -> false
        }
    }

    fun cleanInn(raw: String, personOnly: Boolean): String {
        val inn = raw.filterNot { it.isWhitespace() }
        if (personOnly && inn.length != 12) fail("ИНН самозанятого состоит из 12 цифр.", Field.INN)
        if (!isValidInn(inn)) fail("Некорректный ИНН: проверьте цифры.", Field.INN)
        return inn
    }

    /** Приводит номер к виду +7XXXXXXXXXX. Принимает +7…, 7…, 8… и 10 цифр без кода. */
    fun normalizePhone(raw: String): String {
        var digits = raw.filter { it in '0'..'9' }
        digits = when {
            digits.length == 11 && (digits[0] == '7' || digits[0] == '8') -> "7" + digits.substring(1)
            digits.length == 10 -> "7$digits"
            else -> fail("Номер телефона должен быть российским: +7XXXXXXXXXX.", Field.PHONE)
        }
        return "+$digits"
    }

    fun cleanName(raw: String, label: String = "Имя", maxLen: Int = 100, field: Field = Field.FULL_NAME): String {
        val name = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
        if (name.length < 2) fail("$label: слишком коротко.", field)
        if (name.length > maxLen) fail("$label: не длиннее $maxLen символов.", field)
        return name
    }

    private val BANK = Regex("^[0-9A-Za-zА-Яа-яЁё «»\"'().\\-]+$")

    /** Название банка для СБП. Номер карты не храним — переводим по номеру телефона. */
    fun cleanBankName(raw: String): String {
        val bank = cleanName(raw, "Название банка", 40, Field.BANK)
        if (!BANK.matches(bank)) fail("Название банка: только буквы, цифры, пробелы и дефис.", Field.BANK)
        if (bank.count { it.isDigit() } >= 6) {
            fail("Не указывайте номер карты или счёта — достаточно названия банка.", Field.BANK)
        }
        return bank
    }

    private val DMY: DateTimeFormatter = DateTimeFormatter.ofPattern("d.M.uuuu").withResolverStyle(ResolverStyle.STRICT)

    fun parseBirthDate(raw: String, today: LocalDate, minAge: Int = 18): LocalDate {
        val born = try {
            LocalDate.parse(raw.trim(), DMY)
        } catch (e: DateTimeParseException) {
            fail("Введите дату в формате ДД.ММ.ГГГГ, например 05.03.2001.", Field.BIRTH_DATE)
        }
        if (born.isAfter(today)) fail("Проверьте дату рождения.", Field.BIRTH_DATE)
        val age = Period.between(born, today).years
        if (age > 100) fail("Проверьте дату рождения.", Field.BIRTH_DATE)
        if (age < minAge) fail("Брать смены можно с $minAge лет.", Field.BIRTH_DATE)
        return born
    }

    private val SHORT_DATE = Regex("^(\\d{1,2})\\.(\\d{1,2})(?:\\.(\\d{4}))?$")

    /** «сегодня», «завтра», ДД.ММ или ДД.ММ.ГГГГ. Без года — ближайшая такая дата. */
    fun parseShiftDate(raw: String, today: LocalDate): LocalDate {
        val text = raw.trim().lowercase()
        if (text == "сегодня") return today
        if (text == "завтра") return today.plusDays(1)
        val match = SHORT_DATE.matchEntire(text)
            ?: fail("Дата в формате ДД.ММ (например 15.07), или «сегодня» / «завтра».", Field.DATE)
        val day = match.groupValues[1].toInt()
        val month = match.groupValues[2].toInt()
        val explicitYear = match.groupValues[3].takeIf { it.isNotEmpty() }?.toInt()
        val parsed = dateOrNull(explicitYear ?: today.year, month, day)?.let {
            if (explicitYear == null && it.isBefore(today)) dateOrNull(today.year + 1, month, day) else it
        }
        return parsed ?: fail("Дата в формате ДД.ММ (например 15.07), или «сегодня» / «завтра».", Field.DATE)
    }

    private fun dateOrNull(year: Int, month: Int, day: Int): LocalDate? =
        try { LocalDate.of(year, month, day) } catch (e: DateTimeException) { null }

    private val TIME_RANGE = Regex("^\\s*(\\d{1,2})[:.](\\d{2})\\s*[-–—]\\s*(\\d{1,2})[:.](\\d{2})\\s*$")

    /** «08:00-20:00». Если конец раньше начала — смена заканчивается на следующий день. */
    fun parseTimeRange(raw: String, day: LocalDate): Pair<LocalDateTime, LocalDateTime> {
        val m = TIME_RANGE.matchEntire(raw)
            ?: fail("Время в формате ЧЧ:ММ-ЧЧ:ММ, например 08:00-20:00.", Field.TIME)
        val (h1, m1, h2, m2) = m.destructured.toList().map { it.toInt() }
        if (h1 > 23 || h2 > 23 || m1 > 59 || m2 > 59) fail("Проверьте время: часы 0–23, минуты 0–59.", Field.TIME)
        return shiftInterval(day, LocalTime.of(h1, m1), LocalTime.of(h2, m2))
    }

    /** Начало и конец смены. Если конец не позже начала — смена заканчивается на следующий день. */
    fun shiftInterval(day: LocalDate, start: LocalTime, end: LocalTime): Pair<LocalDateTime, LocalDateTime> {
        val startsAt = day.atTime(start)
        var endsAt = day.atTime(end)
        if (!endsAt.isAfter(startsAt)) endsAt = endsAt.plusDays(1)
        return startsAt to endsAt
    }

    fun parsePositiveInt(raw: String, label: String, min: Int, max: Int, field: Field): Int {
        val digits = raw.trim().lowercase().replace(Regex("[\\s₽рубр.]"), "")
        if (digits.isEmpty() || !digits.all { it in '0'..'9' }) fail("$label: введите число.", field)
        val value = digits.toLongOrNull()?.takeIf { it <= Int.MAX_VALUE }?.toInt()
        if (value == null || value !in min..max) fail("$label: от $min до $max.", field)
        return value
    }

    private val NUM = "(-?\\d{1,3}(?:[.,]\\d+)?)"
    private val PLAIN = Regex("^\\s*$NUM\\s*[,;\\s]\\s*$NUM\\s*$")
    private val GEO_URI = Regex("geo:$NUM,$NUM")
    private val LON_LAT_PARAMS = listOf("ll", "pt", "whatshere[point]", "rtext", "m")
    private val LAT_LON_PARAMS = listOf("q", "query", "destination", "daddr", "center")
    private val AT_LAT_LON = Regex("@$NUM,$NUM")

    /**
     * Координаты из текста: «44.95, 34.10», geo:-ссылка или ссылка на Яндекс Карты, 2ГИС,
     * Google Maps. Возвращает (широта, долгота) или null, если координат нет.
     */
    fun parseCoordinates(raw: String): Pair<Double, Double>? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        PLAIN.matchEntire(text)?.let { return latLon(it.groupValues[1], it.groupValues[2]) }
        GEO_URI.find(text)?.let { return latLon(it.groupValues[1], it.groupValues[2]) }
        val decoded = try { URLDecoder.decode(text, "UTF-8") } catch (e: IllegalArgumentException) { text }
        val params = decoded.substringAfter('?', "").split('&').mapNotNull {
            val key = it.substringBefore('=', "")
            val value = it.substringAfter('=', "")
            if (key.isEmpty() || value.isEmpty()) null else key to value
        }.toMap()
        val isGoogle = "google." in decoded || "goo.gl" in decoded
        if (!isGoogle) {
            for (key in LON_LAT_PARAMS) {
                pair(params[key]?.substringBefore('~')?.substringBefore('/'))?.let { (lon, lat) -> return latLon(lat, lon) }
            }
            Regex("/geo/$NUM,$NUM").find(decoded)?.let { return latLon(it.groupValues[2], it.groupValues[1]) }
        }
        for (key in LAT_LON_PARAMS) {
            pair(params[key])?.let { (lat, lon) -> return latLon(lat, lon) }
        }
        AT_LAT_LON.find(decoded)?.let { return latLon(it.groupValues[1], it.groupValues[2]) }
        return null
    }

    private fun pair(value: String?): Pair<String, String>? {
        val m = value?.let { Regex("^\\s*$NUM\\s*,\\s*$NUM").find(it) } ?: return null
        return m.groupValues[1] to m.groupValues[2]
    }

    private fun latLon(latRaw: String, lonRaw: String): Pair<Double, Double>? {
        val lat = latRaw.replace(',', '.').toDoubleOrNull() ?: return null
        val lon = lonRaw.replace(',', '.').toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return lat to lon
    }
}
