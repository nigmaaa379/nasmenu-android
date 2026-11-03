package ru.nasmenu.core.model

import kotlinx.serialization.Serializable

/** Вид сбоя — как на сервере (`POST /api/v1/crashes`). */
object CrashKind {
    const val CRASH = "crash"
    /** Приложение не отвечало (ANR), Android сам его закрыл. */
    const val ANR = "anr"
    /** Падение в нативном коде (библиотеки карт, шифрования). */
    const val NATIVE = "native"
}

/**
 * Отчёт о падении. Сохраняется на телефоне в момент сбоя и уходит на сервер при следующем запуске,
 * без сторонних сервисов: стек, версия приложения и Android, модель телефона. Личных данных нет.
 */
@Serializable
data class CrashReport(
    val kind: String = CrashKind.CRASH,
    val title: String,
    val message: String = "",
    val stack: String = "",
    val appVersion: String = "",
    val osVersion: String = "",
    val device: String = "",
    /** Когда случилось (мс от эпохи) — старые отчёты выбрасываются, не отправляясь. */
    val occurredAt: Long = 0,
    val platform: String = "android",
)

/** Ответ сервера: номер отчёта и новая ли это ошибка (одинаковые сбои группируются). */
@Serializable
data class CrashAck(val id: Int = 0, val new: Boolean = false)
