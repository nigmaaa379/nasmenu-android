package ru.nasmenu.core.domain

import ru.nasmenu.core.model.Meta
import ru.nasmenu.core.model.ShiftDraft
import java.time.Duration
import java.time.Instant

fun ShiftDraft.trimmed(): ShiftDraft = copy(title = title.trim(), address = address.trim(), description = description.trim())

private fun String.scalars(): Int = codePointCount(0, length)

/** Проверка черновика смены — те же пределы, что у сервера. Ключи — имена полей API. */
fun ShiftDraft.issues(meta: Meta, now: Instant): Map<String, String> {
    val draft = trimmed()
    val rules = meta.rules
    val issues = linkedMapOf<String, String>()
    if (meta.category(draft.category) == null) issues["category"] = "Выберите категорию."
    if (draft.title.scalars() !in 3..100) issues["title"] = "Название смены — от 3 до 100 символов."
    if (draft.address.scalars() !in 5..200) issues["address"] = "Адрес — от 5 до 200 символов."
    if (draft.description.scalars() > 1000) issues["description"] = "Описание — не длиннее 1000 символов."
    if (draft.pay !in rules.minPay..rules.maxPay) {
        issues["pay"] = "Оплата за смену — от ${Format.money(rules.minPay)} до ${Format.money(rules.maxPay)}."
    }
    if (draft.slots !in 1..rules.maxSlots) issues["slots"] = "Количество мест — от 1 до ${rules.maxSlots}."
    if (draft.startsAt < now.plusSeconds(rules.minLeadMin * 60L)) {
        issues["starts_at"] = "Смена должна начинаться не раньше чем через ${Format.minutes(rules.minLeadMin)}."
    } else if (draft.startsAt > now.plusSeconds(rules.maxAheadDays * 86_400L)) {
        issues["starts_at"] = "Публиковать смены можно не более чем на ${rules.maxAheadDays} дней вперёд."
    }
    val duration = Duration.between(draft.startsAt, draft.endsAt).seconds
    if (duration !in rules.minDurationH * 3600L..rules.maxDurationH * 3600L) {
        issues["ends_at"] = "Длительность смены — от ${rules.minDurationH} до ${rules.maxDurationH} часов."
    }
    val center = meta.city(draft.city)
    if (center != null) {
        val distance = Geo.distanceMeters(draft.lat, draft.lon, center.lat, center.lon)
        if (distance > rules.maxDistanceFromCityKm * 1000.0) {
            issues["location"] = "Точка на карте далеко от города ${draft.city}. Поставьте метку у объекта."
        }
    } else {
        issues["city"] = "Выберите город."
    }
    return issues
}
