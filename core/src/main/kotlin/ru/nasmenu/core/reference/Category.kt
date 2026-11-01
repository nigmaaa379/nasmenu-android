package ru.nasmenu.core.reference

enum class Category(val code: String, val title: String) {
    WAREHOUSE("warehouse", "Склад и сборка заказов"),
    HOSPITALITY("hospitality", "Отели и гостиницы"),
    FOOD("food", "Кафе и рестораны"),
    CLEANING("cleaning", "Клининг"),
    RETAIL("retail", "Магазины"),
    AGRO("agro", "Сельское хозяйство"),
    CONSTRUCTION("construction", "Стройка и разнорабочие"),
    PROMO("promo", "Промо и мероприятия"),
    DELIVERY("delivery", "Доставка");

    companion object {
        fun fromCode(code: String): Category? = entries.firstOrNull { it.code == code }
    }
}
