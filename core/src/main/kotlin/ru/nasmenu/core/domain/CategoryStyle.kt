package ru.nasmenu.core.domain

/** Ключ иконки категории; UI сопоставляет его с векторной иконкой (как SF Symbol в iOS). */
enum class CategoryIcon { WAREHOUSE, HOSPITALITY, FOOD, CLEANING, RETAIL, AGRO, CONSTRUCTION, PROMO, DELIVERY, OTHER }

object CategoryStyle {
    fun icon(code: String): CategoryIcon = when (code) {
        "warehouse" -> CategoryIcon.WAREHOUSE
        "hospitality" -> CategoryIcon.HOSPITALITY
        "food" -> CategoryIcon.FOOD
        "cleaning" -> CategoryIcon.CLEANING
        "retail" -> CategoryIcon.RETAIL
        "agro" -> CategoryIcon.AGRO
        "construction" -> CategoryIcon.CONSTRUCTION
        "promo" -> CategoryIcon.PROMO
        "delivery" -> CategoryIcon.DELIVERY
        else -> CategoryIcon.OTHER
    }
}
