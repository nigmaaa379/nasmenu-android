package ru.nasmenu.core.reference

data class City(val name: String, val region: String, val lat: Double, val lon: Double)

data class Region(val name: String, val cities: List<City>)

/** Регионы и города, в которых работает сервис, с приблизительными координатами центров. */
object Regions {
    const val MAX_DISTANCE_FROM_CITY_KM = 40

    val all: List<Region> = listOf(
        region(
            "Крым",
            "Симферополь" to (44.952 to 34.102), "Севастополь" to (44.616 to 33.525),
            "Ялта" to (44.495 to 34.166), "Евпатория" to (45.190 to 33.367),
            "Феодосия" to (45.031 to 35.382), "Керчь" to (45.357 to 36.468),
            "Алушта" to (44.676 to 34.410), "Судак" to (44.851 to 34.975),
        ),
        region(
            "ДНР",
            "Донецк" to (48.015 to 37.802), "Мариуполь" to (47.097 to 37.543),
            "Макеевка" to (48.048 to 37.926), "Горловка" to (48.300 to 38.050),
            "Енакиево" to (48.233 to 38.211), "Харцызск" to (48.042 to 38.150),
        ),
        region(
            "ЛНР",
            "Луганск" to (48.574 to 39.307), "Алчевск" to (48.467 to 38.817),
            "Северодонецк" to (48.948 to 38.487), "Лисичанск" to (48.904 to 38.442),
            "Стаханов" to (48.565 to 38.648), "Краснодон" to (48.293 to 39.738),
        ),
    )

    val cities: List<City> = all.flatMap { it.cities }

    private val byName: Map<String, City> = cities.associateBy { it.name }

    fun city(name: String): City? = byName[name]

    fun regionOf(city: String): String? = byName[city]?.region

    fun isSupported(city: String): Boolean = city in byName

    private fun region(name: String, vararg cities: Pair<String, Pair<Double, Double>>) =
        Region(name, cities.map { (city, coords) -> City(city, name, coords.first, coords.second) })
}
