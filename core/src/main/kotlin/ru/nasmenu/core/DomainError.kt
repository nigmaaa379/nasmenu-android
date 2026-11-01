package ru.nasmenu.core

/** Поле формы, к которому относится ошибка, — чтобы подсветить его в интерфейсе. */
enum class Field {
    FULL_NAME, BIRTH_DATE, PHONE, CITY, INN, COMPANY_NAME, CONTACT_NAME, BANK,
    TITLE, CATEGORY, DATE, TIME, PAY, SLOTS, ADDRESS, LOCATION, DESCRIPTION, CODE, CONSENT,
}

/** Нарушение бизнес-правила. Текст безопасно показывать пользователю. */
class DomainError(message: String, val field: Field? = null) : Exception(message)

internal fun fail(message: String, field: Field? = null): Nothing = throw DomainError(message, field)
