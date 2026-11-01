package ru.nasmenu.core

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class FormatTest {
    private val nb = '\u00A0'

    @Test
    fun `деньги с неразрывными пробелами`() {
        assertEquals("500$nb₽", Format.money(500))
        assertEquals("2${nb}500$nb₽", Format.money(2500))
        assertEquals("1${nb}250${nb}000$nb₽", Format.money(1_250_000))
    }

    @Test
    fun `даты, дни недели и часы`() {
        val start = LocalDateTime.of(2026, 7, 14, 8, 0)
        assertEquals("14.07 (вт), 08:00–20:00", Format.range(start, start.withHour(20)))
        assertEquals("14.07 в 08:00", Format.dateTime(start))
        assertEquals("12${nb}ч", Format.hours(12.0))
        assertEquals("7,5${nb}ч", Format.hours(7.5))
        assertEquals("4,67", Format.rating(4.67))
        assertEquals("5", Format.rating(5.0))
        assertEquals("4,5", Format.rating(4.5))
    }

    @Test
    fun `телефон и склонения`() {
        assertEquals("+7 978 123-45-67", Format.phone("+79781234567"))
        assertEquals("место", Format.plural(1, "место", "места", "мест"))
        assertEquals("места", Format.plural(3, "место", "места", "мест"))
        assertEquals("мест", Format.plural(11, "место", "места", "мест"))
        assertEquals("мест", Format.plural(25, "место", "места", "мест"))
        assertEquals("место", Format.plural(101, "место", "места", "мест"))
    }
}
