package ru.nasmenu.core.demo

import ru.nasmenu.core.domain.Validation
import ru.nasmenu.core.model.CompanyLookup

internal object DemoRegistry {
    /** Демо-ЕГРЮЛ: любой корректный ИНН «находится»; 7728168971 — ликвидированная компания. */
    fun company(inn: String): CompanyLookup? {
        if (!Validation.isValidInn(inn)) return null
        if (inn.length == 12) {
            return CompanyLookup(
                legalForm = "ip", inn = inn, ogrn = "304500116000157", fullName = "Индивидуальный предприниматель Иванов Иван Иванович",
                shortName = "ИП Иванов И. И.", legalAddress = "", status = "active", statusTitle = "Действует",
                managerName = "Иванов Иван Иванович", managerPost = "Индивидуальный предприниматель",
            )
        }
        val liquidated = inn == "7728168971"
        return CompanyLookup(
            legalForm = "ooo", inn = inn, kpp = inn.take(4) + "01001", ogrn = "1027700132195",
            fullName = "Общество с ограниченной ответственностью «Демо ${inn.takeLast(3)}»", shortName = "ООО «Демо ${inn.takeLast(3)}»",
            legalAddress = "295000, Республика Крым, г. Симферополь, ул. Киевская, д. 1",
            status = if (liquidated) "liquidated" else "active", statusTitle = if (liquidated) "Ликвидирована" else "Действует",
            active = !liquidated, managerName = "Петров Пётр Петрович", managerPost = "Генеральный директор",
        )
    }
}
