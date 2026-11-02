package ru.nasmenu.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

/** Вид документа: оферта, договор и акт по смене, счёт на пополнение. */
@Serializable
enum class DocumentKind(val wire: String) {
    @SerialName("offer") OFFER("offer"),
    @SerialName("contract") CONTRACT("contract"),
    @SerialName("act") ACT("act"),
    @SerialName("invoice") INVOICE("invoice"),
}

@Serializable
enum class DocumentStatus {
    @SerialName("signed") SIGNED,
    /** Акт ждёт подписи стороны. */
    @SerialName("awaiting") AWAITING,
    @SerialName("cancelled") CANCELLED,
    /** Счёт выставлен, ждёт оплаты. */
    @SerialName("issued") ISSUED,
    @SerialName("paid") PAID,
}

/** Сторона документа. */
@Serializable
enum class DocumentParty {
    @SerialName("employer") EMPLOYER,
    @SerialName("worker") WORKER,
}

/** Простая электронная подпись стороны: кто, когда и как подписал (публикация смены, запись, кнопка в приложении). */
@Serializable
data class DocumentSignature(
    val party: DocumentParty,
    val signer: String,
    @Serializable(InstantSerializer::class) val signedAt: Instant,
    val how: String = "",
)

/** Документ из `GET /api/v1/documents`: содержимое и PDF — на сервере, здесь — карточка и подписи. */
@Serializable
data class Document(
    val id: Int,
    val kind: DocumentKind,
    val kindTitle: String = "",
    val number: String,
    val title: String,
    val status: DocumentStatus,
    val statusTitle: String = "",
    val amount: Int = 0,
    @Serializable(InstantSerializer::class) val createdAt: Instant,
    val shiftId: Int? = null,
    val bookingId: Int? = null,
    val topupId: Int? = null,
    /** Вторая сторона: компания для исполнителя, исполнитель для компании, получатель для счёта. */
    val counterparty: String? = null,
    /** Можно подписать сейчас (акт, который ждёт подписи пользователя). */
    val canSign: Boolean = false,
    /** SHA-256 содержимого: та же сумма — в PDF и в журнале подписей. */
    val contentHash: String = "",
    val signatures: List<DocumentSignature> = emptyList(),
) {
    fun signature(party: DocumentParty): DocumentSignature? = signatures.firstOrNull { it.party == party }
}

/** Страница документов и сколько актов ждут подписи пользователя. */
data class DocumentList(val items: List<Document>, val hasMore: Boolean, val awaiting: Int)

/** Ответ `POST /documents/{id}/link`: ссылка на PDF живёт несколько минут и открывается без токена. */
@Serializable
data class DocumentLink(
    val url: String,
    @Serializable(InstantSerializer::class) val expiresAt: Instant? = null,
    val filename: String = "",
)

/** Статус оферты пользователя (`me.offer`). */
@Serializable
data class OfferStatus(
    val version: String,
    val accepted: Boolean,
    val url: String = "",
    @Serializable(InstantSerializer::class) val acceptedAt: Instant? = null,
    /** Сервер не даст записаться, опубликовать смену или выставить счёт, пока оферта не принята. */
    val required: Boolean = true,
) {
    val needsAcceptance: Boolean get() = required && !accepted
}

/** Ответ `POST /legal/offer/accept`. */
@Serializable
data class OfferAcceptance(val offer: OfferStatus, val document: Document)

/** Документы в `meta`. */
@Serializable
data class DocumentsMeta(
    val offerVersion: String = "",
    val offerUrl: String = "",
    val offerRequired: Boolean = false,
)
