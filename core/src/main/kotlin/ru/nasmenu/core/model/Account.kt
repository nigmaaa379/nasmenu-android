package ru.nasmenu.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

@Serializable
enum class Role {
    @SerialName("worker") WORKER,
    @SerialName("employer") EMPLOYER,
}

/**
 * Текущий пользователь (`GET /api/v1/me`). Аккаунт один, способов входа может быть несколько:
 * Telegram, почта, телефон, Яндекс ID, VK ID, Apple. [telegramId] — если привязан Telegram (уведомления бота).
 */
@Serializable
data class Me(
    val userId: Long = 0,
    val telegramId: Long? = null,
    val isAdmin: Boolean = false,
    val registered: Boolean,
    val profile: Profile? = null,
    val identities: List<Identity> = emptyList(),
    /** Данные от способов входа для анкеты (только до регистрации). */
    val prefill: Prefill? = null,
    /** Оферта сервиса: `null` — старый сервер или анкета не заполнена. */
    val offer: OfferStatus? = null,
    /** Сколько актов ждут подписи пользователя. */
    val documentsAwaiting: Int = 0,
    /** Обращения в поддержку с непрочитанным ответом. */
    val supportUnread: Int = 0,
) {
    fun hasIdentity(provider: String): Boolean = identities.any { it.provider == provider }
}

/** Способ входа аккаунта (`/api/v1/me/identities`). */
@Serializable
data class Identity(
    val id: Long,
    val provider: String,
    val title: String = "",
    val display: String = "",
    @Serializable(InstantSerializer::class) val createdAt: Instant? = null,
    /** `false` — способ, с которым аккаунт создан в боте: его отвязать нельзя. */
    val removable: Boolean = true,
)

/** Подсказки для анкеты: имя, почта, телефон, дата рождения (`ГГГГ-ММ-ДД`) от Яндекса, VK или Apple. */
@Serializable
data class Prefill(
    val fullName: String? = null,
    val email: String? = null,
    val phone: String? = null,
    val birthDate: String? = null,
)

/** Способы входа, которые знает приложение. Сервер присылает включённые в `meta.auth.methods`. */
enum class AuthMethod(val wire: String, val title: String) {
    TELEGRAM("telegram", "Telegram"),
    EMAIL("email", "Почта"),
    PHONE("phone", "Телефон"),
    YANDEX("yandex", "Яндекс ID"),
    VK("vk", "VK ID"),
    APPLE("apple", "Apple");

    val isOAuth: Boolean get() = this == YANDEX || this == VK
    val otpChannel: OtpChannel? get() = when (this) {
        EMAIL -> OtpChannel.EMAIL
        PHONE -> OtpChannel.PHONE
        else -> null
    }

    companion object {
        fun of(wire: String): AuthMethod? = entries.firstOrNull { it.wire == wire }
    }
}

enum class OtpChannel(val wire: String) { EMAIL("email"), PHONE("phone") }

/** Отправленный код: куда (маской), сколько живёт, когда можно запросить снова. */
@Serializable
data class OtpChallenge(
    val id: String,
    val channel: String,
    val maskedDestination: String,
    @Serializable(InstantSerializer::class) val expiresAt: Instant,
    val resendAfterS: Int = 60,
    val codeLength: Int = 6,
)

/** Вход через Яндекс ID или VK ID: страница провайдера и секрет для обмена (секрет не покидает приложение). */
@Serializable
data class OAuthStart(
    val id: String,
    val secret: String,
    @Serializable(InstantSerializer::class) val expiresAt: Instant,
    val authorizeUrl: String,
    val callbackScheme: String = "nasmenu",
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
    /** Статус самозанятого или ИП (только у исполнителя). Старый сервер не присылает — запись не ограничена. */
    val tax: TaxInfo? = null,
    /** Реквизиты компании (только у работодателя; `null` — ещё не заполнены). */
    val company: Company? = null,
    /** Мгновенные выплаты по умолчанию (исполнитель). */
    val instantPayouts: Boolean? = null,
    /** Уровень исполнителя. */
    val level: WorkerLevel? = null,
    /** Тариф компании (работодатель). */
    val tariff: Subscription? = null,
) {
    val isWorker: Boolean get() = role == Role.WORKER
    val isEmployer: Boolean get() = role == Role.EMPLOYER
    val canBook: Boolean get() = isWorker && (tax?.canBook ?: true)
}

@Serializable
enum class TaxStatus {
    @SerialName("pending") PENDING,
    @SerialName("confirmed") CONFIRMED,
    @SerialName("not_registered") NOT_REGISTERED,
    @SerialName("error") ERROR,
}

/**
 * Налоговый статус исполнителя: брать смены могут только самозанятые (НПД) или ИП.
 * Сервер проверяет статус в ФНС сам; [message] — что это значит и что делать.
 */
@Serializable
data class TaxInfo(
    val status: TaxStatus = TaxStatus.PENDING,
    /** `npd` — самозанятый, `ip` — индивидуальный предприниматель. */
    val form: String? = null,
    val formTitle: String? = null,
    val ogrnip: String? = null,
    @Serializable(InstantSerializer::class) val checkedAt: Instant? = null,
    val canBook: Boolean = false,
    val message: String = "",
    val myTaxUrl: String = "https://npd.nalog.ru/app/",
) {
    /** Статус ещё не определён — сервер досчитает сам, экран может обновиться позже. */
    val isChecking: Boolean get() = status == TaxStatus.PENDING || status == TaxStatus.ERROR
}

/** Реквизиты компании-заказчика — попадают в договоры и акты. */
@Serializable
data class Company(
    val legalForm: String = "ooo",
    val legalFormTitle: String = "",
    val inn: String,
    val kpp: String = "",
    val ogrn: String = "",
    val fullName: String,
    val shortName: String = "",
    val legalAddress: String = "",
    /** `registry` — сверено с ЕГРЮЛ/ЕГРИП, `manual` — введено вручную (сверит администратор). */
    val source: String = "manual",
    val registryStatus: String = "",
    val signatoryName: String = "",
    val signatoryPosition: String = "",
    val signatoryBasis: String = "charter",
    val signatoryBasisTitle: String = "",
    val signatoryDoc: String = "",
    val bik: String = "",
    val bankName: String = "",
    val account: String = "",
    val corrAccount: String = "",
    val docEmail: String = "",
    @Serializable(InstantSerializer::class) val checkedAt: Instant? = null,
    @Serializable(InstantSerializer::class) val updatedAt: Instant? = null,
) {
    val isIndividual: Boolean get() = legalForm == "ip"
    val fromRegistry: Boolean get() = source == "registry"

    fun requisites(): CompanyRequisites = CompanyRequisites(
        legalForm = legalForm, inn = inn, kpp = kpp, ogrn = ogrn, fullName = fullName, shortName = shortName,
        legalAddress = legalAddress, signatoryName = signatoryName, signatoryPosition = signatoryPosition,
        signatoryBasis = signatoryBasis, signatoryDoc = signatoryDoc, bik = bik, bankName = bankName,
        account = account, corrAccount = corrAccount, docEmail = docEmail,
    )
}

/** Реквизиты в запросе регистрации и `PUT /api/v1/me/company`. Ошибки сервера — по полям `company.<поле>`. */
@Serializable
data class CompanyRequisites(
    val legalForm: String,
    val inn: String,
    val kpp: String = "",
    val ogrn: String,
    val fullName: String,
    val shortName: String = "",
    val legalAddress: String = "",
    val signatoryName: String,
    val signatoryPosition: String,
    val signatoryBasis: String,
    val signatoryDoc: String = "",
    val bik: String,
    val bankName: String,
    val account: String,
    val corrAccount: String,
    val docEmail: String,
)

/** Сведения ЕГРЮЛ/ЕГРИП по ИНН (`GET /api/v1/lookup/company`) — для автозаполнения формы. */
@Serializable
data class CompanyLookup(
    val legalForm: String,
    val inn: String,
    val kpp: String = "",
    val ogrn: String = "",
    val fullName: String,
    val shortName: String = "",
    val legalAddress: String = "",
    val status: String = "active",
    val statusTitle: String = "",
    val active: Boolean = true,
    val managerName: String = "",
    val managerPost: String = "",
)

/** Банк по БИК (`GET /api/v1/lookup/bank`). */
@Serializable
data class BankLookup(val bik: String, val name: String, val corrAccount: String = "")

/** Вход через Telegram-бота: ссылка для бота и секрет опроса (секрет не покидает приложение). */
@Serializable
data class LoginStart(
    val id: String,
    val secret: String,
    @Serializable(InstantSerializer::class) val expiresAt: Instant,
    val deepLink: String,
    val appLink: String,
)

/**
 * Сессия: короткий access-токен и долгий refresh-токен для его продления.
 * Старые сохранённые токены (без refresh) читаются и просто истекают, как раньше.
 */
@Serializable
data class SessionToken(
    val accessToken: String,
    val tokenType: String = "Bearer",
    @Serializable(InstantSerializer::class) val expiresAt: Instant,
    val refreshToken: String? = null,
    @Serializable(InstantSerializer::class) val refreshExpiresAt: Instant? = null,
    val userId: Long = 0,
    val method: String = "telegram",
) {
    fun isValid(now: Instant): Boolean = expiresAt.isAfter(now)
    fun canRefresh(now: Instant): Boolean = refreshToken != null && refreshExpiresAt?.isAfter(now) == true
}

sealed interface LoginPoll {
    data object Pending : LoginPoll
    data class Approved(val token: SessionToken) : LoginPoll
    /** Вход был привязкой способа к текущему аккаунту — сессия не меняется. */
    data class Linked(val identity: Identity) : LoginPoll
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

/** Регистрация компании: телефон и город профиля, контактное лицо (по умолчанию — подписант) и реквизиты. */
@Serializable
data class EmployerRegistration(
    val role: Role = Role.EMPLOYER,
    val consent: Boolean,
    val contactName: String = "",
    val phone: String,
    val city: String,
    val company: CompanyRequisites,
)

/** Повторная проверка статуса самозанятого; [inn] — исправленный ИНН (пока статус не подтверждён). */
@Serializable
data class TaxCheckRequest(val inn: String? = null)

/** Частичное обновление профиля: `null` — поле не меняется. */
@Serializable
data class ProfileUpdate(
    val city: String? = null,
    val notifyNew: Boolean? = null,
    val payoutBank: String? = null,
    val instantPayouts: Boolean? = null,
)
