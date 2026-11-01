package ru.nasmenu.core

import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ValidationTest {
    private val today = LocalDate.of(2026, 7, 10)

    @Test
    fun `ИНН проверяется по контрольным цифрам`() {
        assertTrue(Validation.isValidInn("7707083893"))      // юрлицо (Сбербанк)
        assertTrue(Validation.isValidInn("500100732259"))    // физлицо
        assertFalse(Validation.isValidInn("7707083894"))
        assertFalse(Validation.isValidInn("500100732258"))
        assertFalse(Validation.isValidInn("12345"))
        assertFalse(Validation.isValidInn("77070838a3"))
        assertFalse(Validation.isValidInn(""))
    }

    @Test
    fun `ИНН самозанятого — только 12 цифр, пробелы убираются`() {
        assertEquals("500100732259", Validation.cleanInn(" 5001 0073 2259 ", personOnly = true))
        val e = assertFailsWith<DomainError> { Validation.cleanInn("7707083893", personOnly = true) }
        assertEquals(Field.INN, e.field)
        assertEquals("7707083893", Validation.cleanInn("7707083893", personOnly = false))
        assertFailsWith<DomainError> { Validation.cleanInn("7707083890", personOnly = false) }
    }

    @Test
    fun `телефон приводится к +7`() {
        assertEquals("+79781234567", Validation.normalizePhone("+7 (978) 123-45-67"))
        assertEquals("+79781234567", Validation.normalizePhone("89781234567"))
        assertEquals("+79781234567", Validation.normalizePhone("9781234567"))
        assertEquals("+79491234567", Validation.normalizePhone("7 949 123 45 67"))
        val e = assertFailsWith<DomainError> { Validation.normalizePhone("+380501234567") }
        assertEquals(Field.PHONE, e.field)
        assertFailsWith<DomainError> { Validation.normalizePhone("123") }
    }

    @Test
    fun `имя схлопывает пробелы и проверяет длину`() {
        assertEquals("Иван Петров", Validation.cleanName("  Иван    Петров "))
        assertFailsWith<DomainError> { Validation.cleanName("И") }
        assertFailsWith<DomainError> { Validation.cleanName("а".repeat(101)) }
    }

    @Test
    fun `банк — только название, без номеров карт`() {
        assertEquals("РНКБ", Validation.cleanBankName(" РНКБ "))
        assertEquals("Банк «Россия»", Validation.cleanBankName("Банк «Россия»"))
        assertFailsWith<DomainError> { Validation.cleanBankName("2202 2000 1234 5678") }
        assertFailsWith<DomainError> { Validation.cleanBankName("<script>") }
    }

    @Test
    fun `дата рождения и 18+`() {
        assertEquals(LocalDate.of(2001, 3, 5), Validation.parseBirthDate("05.03.2001", today))
        assertEquals(LocalDate.of(2008, 7, 10), Validation.parseBirthDate("10.07.2008", today)) // ровно 18
        assertEquals("Брать смены можно с 18 лет.", assertFailsWith<DomainError> {
            Validation.parseBirthDate("11.07.2008", today)
        }.message)
        assertFailsWith<DomainError> { Validation.parseBirthDate("31.02.2000", today) }
        assertFailsWith<DomainError> { Validation.parseBirthDate("2000-01-01", today) }
        assertFailsWith<DomainError> { Validation.parseBirthDate("01.01.1900", today) }
        assertFailsWith<DomainError> { Validation.parseBirthDate("01.01.2030", today) }
    }

    @Test
    fun `дата смены — сегодня, завтра, ДД_ММ с переходом года`() {
        assertEquals(today, Validation.parseShiftDate("Сегодня", today))
        assertEquals(today.plusDays(1), Validation.parseShiftDate("завтра", today))
        assertEquals(LocalDate.of(2026, 7, 15), Validation.parseShiftDate("15.07", today))
        assertEquals(LocalDate.of(2027, 1, 5), Validation.parseShiftDate("5.1", today))
        assertEquals(LocalDate.of(2026, 12, 31), Validation.parseShiftDate("31.12.2026", today))
        assertFailsWith<DomainError> { Validation.parseShiftDate("32.01", today) }
        assertFailsWith<DomainError> { Validation.parseShiftDate("послезавтра", today) }
    }

    @Test
    fun `интервал смены и переход через полночь`() {
        val (s, e) = Validation.parseTimeRange("08:00-20:00", today)
        assertEquals(LocalDateTime.of(2026, 7, 10, 8, 0), s)
        assertEquals(LocalDateTime.of(2026, 7, 10, 20, 0), e)
        val (s2, e2) = Validation.parseTimeRange("22.00 – 6.00", today)
        assertEquals(LocalDateTime.of(2026, 7, 10, 22, 0), s2)
        assertEquals(LocalDateTime.of(2026, 7, 11, 6, 0), e2)
        assertFailsWith<DomainError> { Validation.parseTimeRange("25:00-26:00", today) }
        assertFailsWith<DomainError> { Validation.parseTimeRange("утром", today) }
    }

    @Test
    fun `положительные числа с рублями и пробелами`() {
        assertEquals(2500, Validation.parsePositiveInt("2 500 ₽", "Оплата", 300, 50_000, Field.PAY))
        assertEquals(3000, Validation.parsePositiveInt("3000 руб.", "Оплата", 300, 50_000, Field.PAY))
        assertEquals("Оплата: от 300 до 50000.", assertFailsWith<DomainError> {
            Validation.parsePositiveInt("100", "Оплата", 300, 50_000, Field.PAY)
        }.message)
        assertFailsWith<DomainError> { Validation.parsePositiveInt("много", "Мест", 1, 100, Field.SLOTS) }
        assertFailsWith<DomainError> { Validation.parsePositiveInt("99999999999999", "Мест", 1, 100, Field.SLOTS) }
    }

    @Test
    fun `координаты из текста и ссылок на карты`() {
        assertEquals(44.952 to 34.102, Validation.parseCoordinates("44.952, 34.102"))
        assertEquals(44.952 to 34.102, Validation.parseCoordinates("44,952 34,102"))
        assertEquals(44.952 to 34.102, Validation.parseCoordinates("geo:44.952,34.102?z=17"))
        // Яндекс Карты: ll и pt — сначала долгота
        assertEquals(44.952 to 34.102, Validation.parseCoordinates("https://yandex.ru/maps/?ll=34.102%2C44.952&z=16"))
        assertEquals(44.952 to 34.102, Validation.parseCoordinates("https://yandex.ru/maps/?pt=34.102,44.952&z=17&l=map"))
        assertEquals(44.952 to 34.102, Validation.parseCoordinates("https://yandex.ru/maps/?whatshere%5Bpoint%5D=34.102%2C44.952&z=17"))
        // 2ГИС
        assertEquals(44.952 to 34.102, Validation.parseCoordinates("https://2gis.ru/simferopol/geo/34.102,44.952"))
        assertEquals(44.952 to 34.102, Validation.parseCoordinates("https://2gis.ru/simferopol?m=34.102%2C44.952%2F17"))
        // Google Maps — сначала широта
        assertEquals(44.952 to 34.102, Validation.parseCoordinates("https://www.google.com/maps/@44.952,34.102,17z"))
        assertEquals(44.952 to 34.102, Validation.parseCoordinates("https://maps.google.com/?q=44.952,34.102"))
        assertNull(Validation.parseCoordinates("ул. Пушкина, 10"))
        assertNull(Validation.parseCoordinates("95.0, 34.1"))
        assertNull(Validation.parseCoordinates(""))
    }
}
