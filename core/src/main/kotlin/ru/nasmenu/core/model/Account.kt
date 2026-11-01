package ru.nasmenu.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

@Serializable
enum class Role {
    @SerialName("worker") WORKER,
    @SerialName("employer") EMPLOYER,
}

/** Текущий пользователь (`GET /api/v1/me`). Telegram ID — общий аккаунт с ботом. */
@Serializable
data class Me(
    val telegramId: Long,
    val isAdmin: Boolean,
    val registered: Boolean,
    val profile: Profile? = null,
)

@Serializable
data class Profile(
    val role: Role,
    val fullName: String,
    val companyName: String? = null,
    val displayName: String,
    val phone: String,
    val region: String,
    val city: String,
    val innMasked: String,
    val birthDate: String? = null,
    val verified: Boolean = false,
    val blocked: Boolean = false,
    val strikes: Int = 0,
    val maxStrikes: Int = 3,
    val notifyNew: Boolean = true,
    val rating: Double? = null,
    val ratingCount: Int = 0,
    val payoutBank: String? = null,
) {
    val isWorker: Boolean get() = role == Role.WORKER
    val isEmployer: Boolean get() = role == Role.EMPLOYER
}

/** Вход через Telegram-бота: ссылка для бота и секрет опроса (секрет не покидает приложение). */
@Serializable
data class LoginStart(
    val id: String,
    val secret: String,
    @Serializable(InstantSerializer::class) val expiresAt: Instant,
    val deepLink: String,
    val appLink: String,
)

@Serializable
data class SessionToken(
    val accessToken: String,
    val tokenType: String = "Bearer",
    @Serializable(InstantSerializer::class) val expiresAt: Instant,
    val telegramId: Long,
)

sealed interface LoginPoll {
    data object Pending : LoginPoll
    data class Approved(val token: SessionToken) : LoginPoll
}

@Serializable
data class WorkerRegistration(
    val role: Role = Role.WORKER,
    val consent: Boolean,
    val fullName: String,
    /** ISO-дата `ГГГГ-ММ-ДД`. */
    val birthDate: String,
    val phone: String,
    val city: String,
    val inn: String,
)

@Serializable
data class EmployerRegistration(
    val role: Role = Role.EMPLOYER,
    val consent: Boolean,
    val companyName: String,
    val contactName: String,
    val phone: String,
    val city: String,
    val inn: String,
)

/** Частичное обновление профиля: `null` — поле не меняется. */
@Serializable
data class ProfileUpdate(
    val city: String? = null,
    val notifyNew: Boolean? = null,
    val payoutBank: String? = null,
)
