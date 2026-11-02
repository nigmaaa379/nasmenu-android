package ru.nasmenu.core.domain

import ru.nasmenu.core.model.Document
import ru.nasmenu.core.model.DocumentKind
import ru.nasmenu.core.model.DocumentParty
import ru.nasmenu.core.model.DocumentStatus

val DocumentStatus.tone: StatusTone
    get() = when (this) {
        DocumentStatus.SIGNED, DocumentStatus.PAID -> StatusTone.POSITIVE
        DocumentStatus.AWAITING, DocumentStatus.ISSUED -> StatusTone.ACCENT
        DocumentStatus.CANCELLED -> StatusTone.NEUTRAL
    }

/** Подписи статусов, если сервер не прислал свою. */
val DocumentStatus.fallbackTitle: String
    get() = when (this) {
        DocumentStatus.SIGNED -> "Подписан"
        DocumentStatus.AWAITING -> "Ждёт подписи"
        DocumentStatus.CANCELLED -> "Расторгнут"
        DocumentStatus.ISSUED -> "Ждёт оплаты"
        DocumentStatus.PAID -> "Оплачен"
    }

val DocumentKind.fallbackTitle: String
    get() = when (this) {
        DocumentKind.OFFER -> "Оферта"
        DocumentKind.CONTRACT -> "Договор"
        DocumentKind.ACT -> "Акт"
        DocumentKind.INVOICE -> "Счёт"
    }

val DocumentParty.title: String
    get() = when (this) {
        DocumentParty.EMPLOYER -> "Заказчик"
        DocumentParty.WORKER -> "Исполнитель"
    }

/** Тексты раздела «Документы». */
object DocumentText {
    /** Фильтры списка: `null` — все документы. */
    val filters: List<Pair<DocumentKind?, String>> = listOf(
        null to "Все",
        DocumentKind.CONTRACT to "Договоры",
        DocumentKind.ACT to "Акты",
        DocumentKind.INVOICE to "Счета",
        DocumentKind.OFFER to "Оферта",
    )

    const val SIGN_EXPLAINED = "Подпись — простая электронная (63-ФЗ): вход в аккаунт подтверждает, что подписываете вы. " +
        "Мы сохраним время, устройство и контрольную сумму документа."
    const val OFFER_SUMMARY = "Оферта описывает, как работает сервис: договор по смене заключается между компанией и исполнителем, " +
        "оплата резервируется заранее и выплачивается после смены, споры решает поддержка. " +
        "Документы подписываются простой электронной подписью — действиями в аккаунте."
    const val OFFER_WHY = "Без принятия оферты нельзя записаться на смену, опубликовать смену или выставить счёт."
    const val EMPTY = "Документов пока нет. Договор появится, когда вы запишетесь на смену или к вашей смене запишется исполнитель."

    fun status(doc: Document): String = doc.statusTitle.ifEmpty { doc.status.fallbackTitle }
    fun kind(doc: Document): String = doc.kindTitle.ifEmpty { doc.kind.fallbackTitle }

    /** «№ Д-000123 · 3 000 ₽» — номер и сумма (у оферты суммы нет). */
    fun subtitle(doc: Document): String = listOfNotNull(
        "№ ${doc.number}",
        doc.amount.takeIf { it > 0 }?.let(Format::money),
        Format.dayMonth(doc.createdAt),
    ).joinToString(" · ")

    /** Для подписи: «Заказчик · ООО Ромашка». */
    fun signer(party: DocumentParty, signer: String): String = "${party.title} · $signer"
}
