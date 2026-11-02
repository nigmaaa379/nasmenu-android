package ru.nasmenu.core.model

import kotlinx.serialization.Serializable
import java.time.Instant

@Serializable
data class AdminUser(
    val id: Long,
    val role: Role,
    val fullName: String,
    val companyName: String? = null,
    val phone: String,
    val region: String,
    val city: String,
    val inn: String,
    val verified: Boolean = false,
    val blocked: Boolean = false,
    val strikes: Int = 0,
    val rating: Double? = null,
    val ratingCount: Int = 0,
    val tax: TaxInfo? = null,
    /** Реквизиты компании для проверки; `null` — не заполнены (подтвердить нельзя). */
    val company: Company? = null,
)

@Serializable
data class AdminPayoutWorker(
    val id: Long,
    val name: String,
    val phone: String,
    val bank: String? = null,
    val inn: String,
)

@Serializable
data class AdminPayout(
    val id: Int,
    val amount: Int,
    val status: PayoutStatus,
    @Serializable(InstantSerializer::class) val createdAt: Instant,
    @Serializable(InstantSerializer::class) val paidAt: Instant? = null,
    val shift: PayoutShift,
    val worker: AdminPayoutWorker,
)

data class PendingPayouts(val items: List<AdminPayout>, val count: Int, val total: Int)

@Serializable
data class AdminStats(
    val workers: Int,
    val employers: Int,
    val employersPending: Int,
    val blocked: Int,
    val openShifts: Int,
    @kotlinx.serialization.SerialName("bookings_30d") val bookings30d: Map<String, Int>,
    val fillRate: Double? = null,
    val payoutsPending: Int,
    @kotlinx.serialization.SerialName("payouts_paid_30d") val payoutsPaid30d: Int,
    val workersByRegion: Map<String, Int>,
    val disputesOpen: Int = 0,
)
