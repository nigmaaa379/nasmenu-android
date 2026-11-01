package ru.nasmenu.core.demo

import ru.nasmenu.core.model.Meta
import ru.nasmenu.core.net.SmenaJson

/** Справочники для демо-режима — копия ответа `GET /api/v1/meta` (та же, что в iOS). */
object DemoMeta {
    val meta: Meta by lazy {
        val text = requireNotNull(DemoMeta::class.java.getResourceAsStream("/ru/nasmenu/core/demo/meta.json")) {
            "Демо-справочник не найден"
        }.bufferedReader(Charsets.UTF_8).use { it.readText() }
        SmenaJson.json.decodeFromString(Meta.serializer(), text)
    }
}
