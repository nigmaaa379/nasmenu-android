package ru.nasmenu.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

/** Тариф компании (`services/pricing.py` сервера). Проценты — от оплаты исполнителю, цены — без НДС. */
@Serializable
data class Tariff(
    val code: String,
    val title: String,
    /** ₽ за 30 дней без НДС; у «Бизнеса» — за каждую точку. */
    val monthly: Int = 0,
    val monthlyWithVat: Int = monthly,
    val perPoint: Boolean = false,
    val maxPoints: Int = 1,
    /** Комиссия за смену новой пары (первые смены исполнителя у компании). */
    val newPct: Double = 0.0,
    /** Комиссия за смену своей команды. */
    val teamPct: Double = 0.0,
    val guaranteePct: Double = 0.0,
    val guaranteeIncluded: Boolean = false,
    val hireFee: Int = 0,
    val audience: String = "",
) {
    fun price(points: Int = 1): Int = monthly * (if (perPoint) points.coerceAtLeast(1) else 1)
    val isFree: Boolean get() = monthly == 0
}

@Serializable
data class PricingExtras(
    val instantPayoutPct: Double = 1.0,
    val urgentFee: Int = 199,
    val insuranceFee: Int = 29,
)

/** Модель цен из `meta.pricing`: `mode = tariffs` — тарифы и опции, `flat` — одна комиссия `escrow.fee_pct`. */
@Serializable
data class PricingInfo(
    val mode: String = "flat",
    val vatPct: Double = 0.0,
    val newPairShifts: Int = 3,
    val freeHireHours: Int = 300,
    val periodDays: Int = 30,
    val tariffs: List<Tariff> = emptyList(),
    val extras: PricingExtras = PricingExtras(),
    /** Обычная выплата уходит через столько часов, мгновенная — сразу. */
    val payoutDelayH: Int = 0,
    /** Первые минуты новую смену видят только своя команда и «Надёжные». */
    val earlyAccessMin: Int = 0,
    val contactsBeforeH: Int = 2,
) {
    val enabled: Boolean get() = mode == "tariffs" && tariffs.isNotEmpty()
    fun tariff(code: String?): Tariff? = tariffs.firstOrNull { it.code == code } ?: tariffs.firstOrNull()
}

/** Подписка компании: текущий тариф, оплаченный период и тариф со следующего периода. */
@Serializable
data class Subscription(
    val tariff: String = "start",
    val title: String = "Старт",
    val points: Int = 1,
    @Serializable(InstantSerializer::class) val until: Instant? = null,
    val next: String? = null,
    val nextTitle: String? = null,
    val price: Int = 0,
    val priceWithVat: Int = 0,
    val newPct: Double = 0.0,
    val teamPct: Double = 0.0,
    val guaranteePct: Double = 0.0,
    val guaranteeIncluded: Boolean = false,
    val hireFee: Int = 0,
)

/** `GET /api/v1/tariffs`: тарифы, текущая подписка и баланс, из которого она оплачивается. */
@Serializable
data class TariffsState(
    val enabled: Boolean = false,
    val vatPct: Double = 0.0,
    val newPairShifts: Int = 3,
    val freeHireHours: Int = 300,
    val periodDays: Int = 30,
    val tariffs: List<Tariff> = emptyList(),
    val extras: PricingExtras = PricingExtras(),
    val current: Subscription = Subscription(),
    val balance: Int = 0,
    /** Сколько списано при смене тарифа (только в ответе `POST /tariff`). */
    val charged: Int? = null,
    /** Автопродление с карты; старый сервер не присылает — продление только с баланса. */
    val autopay: Autopay = Autopay(),
)

/** Карта компании, с которой продлевается тариф. */
@Serializable
data class AutopayCard(val id: Int, val title: String = "")

/**
 * Автопродление тарифа: в конце периода сервер списывает с баланса, а если не хватает — с сохранённой карты.
 * [available] — на сервере подключены тарифы и оплата картой.
 */
@Serializable
data class Autopay(
    val available: Boolean = false,
    val enabled: Boolean = false,
    val card: AutopayCard? = null,
    val order: String = "balance_then_card",
) {
    val active: Boolean get() = enabled && card != null
}

@Serializable
data class TariffPreview(val tariff: String, val points: Int = 1, val charge: Int = 0, val balance: Int = 0)

/** Расшифровка цены смены: выплаты исполнителям и услуги сервиса (fee — с НДС). */
@Serializable
data class PriceBreakdown(
    val amount: Int = 0,
    val commission: Int = 0,
    val commissionPct: Double = 0.0,
    val guarantee: Int = 0,
    val urgent: Int = 0,
    val insurance: Int = 0,
    val vat: Int = 0,
    val fee: Int = commission + guarantee + urgent + insurance + vat,
    val total: Int = amount + fee,
    val teamOnly: Boolean = false,
)

@Serializable
data class ShiftQuote(val breakdown: PriceBreakdown, val tariff: String = "start", val guaranteeIncluded: Boolean = false)

@Serializable
enum class TeamSource {
    /** Компания пригласила сама по коду — сразу ставка команды. */
    @SerialName("invite") INVITE,
    /** Вступил по коду, но познакомились через сервис. */
    @SerialName("platform") PLATFORM,
    /** Попал в команду сам после первых смен у компании. */
    @SerialName("auto") AUTO,
}

@Serializable
enum class MemberStatus {
    @SerialName("active") ACTIVE,
    @SerialName("hired") HIRED,
}

@Serializable
enum class HireStatus {
    @SerialName("pending") PENDING,
    @SerialName("accepted") ACCEPTED,
    @SerialName("declined") DECLINED,
    @SerialName("cancelled") CANCELLED,
    @SerialName("expired") EXPIRED,
}

@Serializable
enum class LevelCode {
    @SerialName("new") NEW,
    @SerialName("regular") REGULAR,
    @SerialName("reliable") RELIABLE,
}

@Serializable
data class PartyRef(val id: Long, val name: String)

/** Предложение компании перейти в штат: плата списана с баланса и вернётся, если исполнитель откажется. */
@Serializable
data class HireOffer(
    val id: Int,
    val status: HireStatus = HireStatus.PENDING,
    val fee: Int = 0,
    val hours: Double = 0.0,
    val message: String = "",
    @Serializable(InstantSerializer::class) val createdAt: Instant,
    @Serializable(InstantSerializer::class) val decidedAt: Instant? = null,
    val employer: PartyRef? = null,
    val worker: PartyRef? = null,
)

@Serializable
data class TeamWorker(
    val id: Long,
    val name: String,
    val phone: String = "",
    val rating: Double? = null,
    val ratingCount: Int = 0,
    val level: LevelCode? = null,
)

/** Исполнитель своей команды компании. */
@Serializable
data class TeamMember(
    val worker: TeamWorker,
    val source: TeamSource = TeamSource.AUTO,
    val status: MemberStatus = MemberStatus.ACTIVE,
    @Serializable(InstantSerializer::class) val since: Instant,
    val completed: Int = 0,
    val hours: Double = 0.0,
    /** Смены этого исполнителя уже идут по ставке своей команды. */
    val teamRate: Boolean = false,
    val newPairLeft: Int = 0,
    /** Плата за перевод в штат с НДС; 0 — бесплатно. */
    val hireFee: Int = 0,
    val freeHireHoursLeft: Double = 0.0,
    val offer: HireOffer? = null,
)

/** `GET /api/v1/team`: код приглашения и состав. */
@Serializable
data class Team(
    val code: String,
    val inviteUrl: String = "",
    val teamPct: Double? = null,
    val newPct: Double? = null,
    val members: List<TeamMember> = emptyList(),
)

@Serializable
data class TeamEmployer(val id: Long, val name: String, val rating: Double? = null, val ratingCount: Int = 0)

/** Команда компании, в которой состоит исполнитель. */
@Serializable
data class WorkerTeam(
    val employer: TeamEmployer,
    val source: TeamSource = TeamSource.AUTO,
    @Serializable(InstantSerializer::class) val since: Instant,
    val completed: Int = 0,
    val hours: Double = 0.0,
)

@Serializable
data class TeamJoin(val employer: PartyRef, val source: TeamSource = TeamSource.PLATFORM, val teams: List<WorkerTeam> = emptyList())

/** Уровень исполнителя: «Новичок» → «Опытный» → «Надёжный» (бесплатные мгновенные выплаты, ранний доступ). */
@Serializable
data class WorkerLevel(
    val code: LevelCode = LevelCode.NEW,
    val title: String = "Новичок",
    val completed: Int = 0,
    val rating: Double? = null,
    val ratingCount: Int = 0,
    val clean: Boolean = true,
    val instantFree: Boolean = false,
    val earlyAccess: Boolean = false,
    val perks: List<String> = emptyList(),
    val hint: String = "",
)
