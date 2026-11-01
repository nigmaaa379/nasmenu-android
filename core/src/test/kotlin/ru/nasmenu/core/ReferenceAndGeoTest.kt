package ru.nasmenu.core

import ru.nasmenu.core.reference.Category
import ru.nasmenu.core.reference.Regions
import ru.nasmenu.core.util.Geo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReferenceAndGeoTest {
    @Test
    fun `20 городов в трёх регионах`() {
        assertEquals(listOf("Крым", "ДНР", "ЛНР"), Regions.all.map { it.name })
        assertEquals(20, Regions.cities.size)
        assertEquals(20, Regions.cities.map { it.name }.toSet().size)
        assertEquals("ДНР", Regions.regionOf("Мариуполь"))
        assertEquals("Крым", Regions.regionOf("Севастополь"))
        assertNull(Regions.regionOf("Москва"))
        assertTrue(Regions.isSupported("Луганск"))
    }

    @Test
    fun `координаты городов лежат в своём регионе`() {
        for (city in Regions.cities) {
            val lat = city.lat
            when (city.region) {
                "Крым" -> assertTrue(lat in 44.3..45.6 && city.lon in 32.4..36.7, city.name)
                else -> assertTrue(lat in 46.9..49.2 && city.lon in 37.0..40.3, city.name)
            }
        }
    }

    @Test
    fun `категории как в боте`() {
        assertEquals(9, Category.entries.size)
        assertEquals(Category.FOOD, Category.fromCode("food"))
        assertNull(Category.fromCode("unknown"))
    }

    @Test
    fun `расстояние по гаверсинусу`() {
        assertEquals(0.0, Geo.distanceM(44.95, 34.10, 44.95, 34.10), 0.001)
        // 0.001° широты ≈ 111 м
        assertEquals(111.2, Geo.distanceM(44.950, 34.10, 44.951, 34.10), 0.5)
        // Симферополь — Севастополь ≈ 62 км по прямой
        val d = Geo.distanceM(44.952, 34.102, 44.616, 33.525) / 1000
        assertTrue(d in 58.0..66.0, "$d")
    }
}
