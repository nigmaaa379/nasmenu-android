package ru.nasmenu.core.demo

import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.Document
import ru.nasmenu.core.model.DocumentKind
import ru.nasmenu.core.model.DocumentParty
import ru.nasmenu.core.model.DocumentSignature
import ru.nasmenu.core.model.DocumentStatus
import ru.nasmenu.core.model.OfferStatus
import ru.nasmenu.core.model.TopupStatus
import ru.nasmenu.core.net.ApiError
import java.time.Duration
import java.time.Instant

/**
 * Документы демо-режима строятся из записей, смен и счетов — как на сервере: договор при записи,
 * акт после подтверждения смены, счёт к пополнению, оферта после принятия.
 */
internal class DemoDocuments(
    private val store: DemoStore,
    private val purse: DemoWallet,
    private val clock: () -> Instant,
    offerAccepted: Boolean,
) {
    companion object {
        const val OFFER_ID = 1
        const val CONTRACT_BASE = 100_000
        const val ACT_BASE = 200_000
        const val INVOICE_BASE = 300_000
        private const val OFFER_SIGN = "кнопка «Принимаю» в приложении"
        private fun error(status: Int, code: String, message: String) = ApiError.Server(status, code, message)
    }

    /** Когда принята оферта; `null` — ещё нет. */
    var offerAcceptedAt: Instant? = if (offerAccepted) Instant.EPOCH else null
        private set
    /** Акты, которые исполнитель подписал в демо. */
    private val signedActs = mutableMapOf<Int, Instant>()

    private val version: String get() = store.meta.documents.offerVersion.ifEmpty { "2026-11-01" }

    fun offerStatus(): OfferStatus = OfferStatus(
        version = version, accepted = offerAcceptedAt != null, url = store.meta.documents.offerUrl,
        acceptedAt = acceptedAt(),
        required = store.meta.documents.offerRequired,
    )

    /** Принятая заранее (демо с готовым профилем) оферта датируется месяцем раньше. */
    private fun acceptedAt(): Instant? = offerAcceptedAt?.let { if (it == Instant.EPOCH) clock().minus(Duration.ofDays(30)) else it }

    fun requireOffer() {
        if (store.meta.documents.offerRequired && offerAcceptedAt == null) {
            throw error(409, "offer_required", "Примите условия оферты сервиса — это займёт минуту: «Профиль» → «Документы».")
        }
    }

    fun accept(version: String): Document {
        if (version != this.version) throw error(409, "conflict", "Оферта обновилась — откройте новую редакцию и примите её.")
        if (offerAcceptedAt == null || offerAcceptedAt == Instant.EPOCH) offerAcceptedAt = clock()
        return all().first { it.kind == DocumentKind.OFFER }
    }

    fun sign(id: Int): Document {
        val doc = all().firstOrNull { it.id == id } ?: throw error(404, "not_found", "Документ не найден.")
        if (!doc.canSign) throw error(409, "conflict", "Документ уже подписан или его нельзя подписать.")
        signedActs[id - ACT_BASE] = clock()
        return all().first { it.id == id }
    }

    fun find(id: Int): Document = all().firstOrNull { it.id == id } ?: throw error(404, "not_found", "Документ не найден.")

    fun awaiting(): Int = all().count { it.canSign }

    /** Все документы пользователя, новые сверху. */
    fun all(): List<Document> {
        val profile = store.me.profile ?: return emptyList()
        val now = clock()
        val docs = mutableListOf<Document>()
        acceptedAt()?.let { signedAt ->
            docs += Document(
                id = OFFER_ID, kind = DocumentKind.OFFER, kindTitle = "Оферта", number = "ОФ-${store.userId}-${version.replace("-", "")}",
                title = "Принятие оферты, редакция $version", status = DocumentStatus.SIGNED, statusTitle = "Подписан",
                createdAt = signedAt, contentHash = hash("offer"),
                signatures = listOf(DocumentSignature(if (profile.isWorker) DocumentParty.WORKER else DocumentParty.EMPLOYER,
                    profile.displayName, signedAt, OFFER_SIGN)),
            )
        }
        val mine = store.bookings.values.filter { b ->
            if (profile.isWorker) b.workerId == store.userId else store.shifts[b.record.shiftId]?.ownerId == store.userId
        }
        for (b in mine) {
            val demoShift = store.shifts[b.record.shiftId] ?: continue
            val shift = demoShift.shift
            val employer = if (profile.isWorker) shift.employer?.name ?: "Компания" else profile.displayName
            val worker = if (profile.isWorker) profile.fullName else store.people[b.workerId]?.profile?.fullName ?: "Исполнитель"
            val counterparty = if (profile.isWorker) employer else worker
            val booked = b.record.createdAt
            val cancelled = b.record.status in setOf(BookingStatus.CANCELLED, BookingStatus.LATE_CANCEL, BookingStatus.SHIFT_CANCELLED)
            docs += Document(
                id = CONTRACT_BASE + b.record.id, kind = DocumentKind.CONTRACT, kindTitle = "Договор",
                number = "Д-%06d".format(b.record.id), title = "Договор оказания услуг: ${shift.title}",
                status = if (cancelled) DocumentStatus.CANCELLED else DocumentStatus.SIGNED,
                statusTitle = if (cancelled) "Расторгнут" else "Подписан", amount = shift.pay, createdAt = booked,
                shiftId = shift.id, bookingId = b.record.id, counterparty = counterparty, contentHash = hash("contract-${b.record.id}"),
                signatures = listOf(
                    DocumentSignature(DocumentParty.EMPLOYER, employer, booked, "публикация смены в аккаунте заказчика"),
                    DocumentSignature(DocumentParty.WORKER, worker, booked, "кнопка «Записаться» на смену"),
                ),
            )
            if (b.record.status == BookingStatus.COMPLETED) {
                val actAt = b.record.checkoutAt ?: shift.endsAt
                val workerSignedAt = signedActs[b.record.id] ?: actAt.plus(Duration.ofHours(2)).takeIf { shift.endsAt < now.minus(Duration.ofDays(5)) }
                val signatures = buildList {
                    add(DocumentSignature(DocumentParty.EMPLOYER, employer, actAt, "подтверждение смены в аккаунте заказчика"))
                    workerSignedAt?.let { add(DocumentSignature(DocumentParty.WORKER, worker, it, "кнопка «Подписать» в приложении")) }
                }
                val signed = workerSignedAt != null
                docs += Document(
                    id = ACT_BASE + b.record.id, kind = DocumentKind.ACT, kindTitle = "Акт",
                    number = "А-%06d".format(b.record.id), title = "Акт об оказании услуг: ${shift.title}",
                    status = if (signed) DocumentStatus.SIGNED else DocumentStatus.AWAITING,
                    statusTitle = if (signed) "Подписан" else "Ждёт подписи",
                    amount = store.payoutFor(b.record.id)?.amount ?: shift.pay, createdAt = actAt,
                    shiftId = shift.id, bookingId = b.record.id, counterparty = counterparty,
                    canSign = profile.isWorker && !signed, contentHash = hash("act-${b.record.id}"), signatures = signatures,
                )
            }
        }
        if (profile.isEmployer) {
            for (t in purse.topups.values) {
                val (status, title) = when (t.status) {
                    TopupStatus.AWAITING -> DocumentStatus.ISSUED to "Ждёт оплаты"
                    TopupStatus.PAID -> DocumentStatus.PAID to "Оплачен"
                    TopupStatus.CANCELLED -> DocumentStatus.CANCELLED to "Отменён"
                }
                docs += Document(
                    id = INVOICE_BASE + t.id, kind = DocumentKind.INVOICE, kindTitle = "Счёт", number = t.number,
                    title = "Счёт на оплату № ${t.number}", status = status, statusTitle = title, amount = t.amount,
                    createdAt = t.createdAt, topupId = t.id, counterparty = t.invoice.recipient?.name, contentHash = hash("invoice-${t.id}"),
                )
            }
        }
        return docs.sortedWith(compareByDescending<Document> { it.createdAt }.thenByDescending { it.id })
    }

    /** Похожая на SHA-256 строка: в демо содержимое не хранится. */
    private fun hash(seed: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest("demo:$seed".toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}
