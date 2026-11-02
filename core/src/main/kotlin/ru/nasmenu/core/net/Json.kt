package ru.nasmenu.core.net

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNamingStrategy

/** Кодеки API: snake_case ↔ camelCase, даты ISO 8601 со смещением. */
object SmenaJson {
    @OptIn(ExperimentalSerializationApi::class)
    val json: Json = Json {
        namingStrategy = JsonNamingStrategy.SnakeCase
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
        encodeDefaults = true
    }

    /** `lateCancel` → `late_cancel`; строки в snake_case не меняются. */
    fun snakeCased(value: String): String = buildString {
        for (ch in value) {
            if (ch.isUpperCase() && ch.code < 128) {
                if (isNotEmpty()) append('_')
                append(ch.lowercaseChar())
            } else {
                append(ch)
            }
        }
    }
}

@Serializable
internal data class ListMeta(
    val hasMore: Boolean? = null,
    val offset: Int? = null,
    val count: Int? = null,
    val total: Int? = null,
    /** Число открытых споров (`/admin/disputes`). */
    val open: Int? = null,
)

@Serializable
internal data class ErrorBody(val code: String, val message: String, val details: List<FieldError>? = null)

@Serializable
internal data class ErrorEnvelope(val error: ErrorBody)
