package ru.nasmenu.core.model

import kotlinx.serialization.Serializable

/** Справочники и правила сервиса (`GET /api/v1/meta`). */
@Serializable
data class Meta(
    val regions: List<Region>,
    val categories: List<ShiftCategory>,
    val rules: Rules,
    val consentText: String,
    val timezone: String,
    val botUsername: String = "",
    val escrow: EscrowRules = EscrowRules(),
    val disputeReasons: DisputeReasons = DisputeReasons(),
    val auth: AuthSettings = AuthSettings(),
) {
    val cities: List<City> get() = regions.flatMap { it.cities }
    fun city(named: String): City? = cities.firstOrNull { it.name == named }
    fun regionOfCity(name: String): Region? = regions.firstOrNull { r -> r.cities.any { it.name == name } }
    fun category(code: String): ShiftCategory? = categories.firstOrNull { it.code == code }
}

/** Включённые на сервере способы входа и параметры кодов. Старый сервер — только Telegram. */
@Serializable
data class AuthSettings(
    val methods: List<String> = listOf("telegram"),
    val otpLength: Int = 6,
    val otpResendS: Int = 60,
) {
    /** Способы, известные приложению, в порядке сервера. */
    val available: List<AuthMethod> get() = methods.mapNotNull(AuthMethod::of).distinct()
}

@Serializable
data class Region(val name: String, val cities: List<City>)

@Serializable
data class City(val name: String, val lat: Double, val lon: Double)

@Serializable
data class ShiftCategory(val code: String, val title: String)

/** Правила сервиса — те же числа, что проверяет сервер. Клиент использует их для подсказок заранее. */
@Serializable
data class Rules(
    val freeCancelHours: Int = 12,
    val maxStrikes: Int = 3,
    val checkinBeforeMin: Int = 30,
    val checkinAfterMin: Int = 60,
    val checkinRadiusM: Int = 300,
    val ratingWindowDays: Int = 7,
    val autoConfirmAfterH: Int = 24,
    val minBookBeforeMin: Int = 30,
    val minLeadMin: Int = 60,
    val maxAheadDays: Int = 60,
    val minDurationH: Int = 1,
    val maxDurationH: Int = 16,
    val minPay: Int = 300,
    val maxPay: Int = 50_000,
    val maxSlots: Int = 100,
    val maxDistanceFromCityKm: Int = 40,
)
