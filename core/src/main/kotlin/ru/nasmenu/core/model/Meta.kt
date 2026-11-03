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
    val tax: TaxMeta = TaxMeta(),
    val company: CompanyMeta = CompanyMeta(),
    val wallet: WalletMeta = WalletMeta(),
    val documents: DocumentsMeta = DocumentsMeta(),
    val support: SupportMeta = SupportMeta(),
    val push: PushMeta = PushMeta(),
    /** Тарифы и опции; старый сервер не присылает — одна комиссия `escrow.fee_pct`. */
    val pricing: PricingInfo = PricingInfo(),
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

/** Кто может брать смены и куда идти оформлять самозанятость. */
@Serializable
data class TaxMeta(
    val forms: List<CodeTitle> = listOf(CodeTitle("npd", "Самозанятый (НПД)"), CodeTitle("ip", "Индивидуальный предприниматель")),
    val myTaxUrl: String = "https://npd.nalog.ru/app/",
    val howToRegister: String = "Оформите статус самозанятого в приложении «Мой налог» — это бесплатно и занимает 5–10 минут.",
)

@Serializable
data class CodeTitle(val code: String, val title: String)

/** Основание подписи договора и для каких форм (`ooo`, `ip`) оно подходит. */
@Serializable
data class SignatoryBasis(val code: String, val title: String, val forms: List<String> = emptyList())

/** Справочники формы реквизитов и включено ли автозаполнение по ИНН и БИК. */
@Serializable
data class CompanyMeta(
    val lookupEnabled: Boolean = false,
    val legalForms: List<CodeTitle> = listOf(CodeTitle("ooo", "Юрлицо (ООО, АО)"), CodeTitle("ip", "Индивидуальный предприниматель")),
    val signatoryBases: List<SignatoryBasis> = listOf(
        SignatoryBasis("charter", "Устав", listOf("ooo")),
        SignatoryBasis("power_of_attorney", "Доверенность", listOf("ooo", "ip")),
        SignatoryBasis("egrip", "Запись в ЕГРИП (ИП подписывает сам)", listOf("ip")),
    ),
) {
    fun bases(form: String): List<SignatoryBasis> = signatoryBases.filter { form in it.forms }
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
