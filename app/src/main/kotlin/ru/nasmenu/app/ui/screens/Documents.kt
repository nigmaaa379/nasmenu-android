package ru.nasmenu.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.nasmenu.app.feature.AppModel
import ru.nasmenu.app.feature.DocumentsModel
import ru.nasmenu.app.feature.Notice
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.ChipButton
import ru.nasmenu.app.ui.design.ChipLabel
import ru.nasmenu.app.ui.design.DashedDivider
import ru.nasmenu.app.ui.design.Dial
import ru.nasmenu.app.ui.design.ErrorState
import ru.nasmenu.app.ui.design.GroundScreen
import ru.nasmenu.app.ui.design.InfoNote
import ru.nasmenu.app.ui.design.LeaderRow
import ru.nasmenu.app.ui.design.LoadingState
import ru.nasmenu.app.ui.design.LocalAppScope
import ru.nasmenu.app.ui.design.PaperCard
import ru.nasmenu.app.ui.design.SIcons
import ru.nasmenu.app.ui.design.SText
import ru.nasmenu.app.ui.design.SmenaButton
import ru.nasmenu.app.ui.design.SmenaSheet
import ru.nasmenu.app.ui.design.StatusBadge
import ru.nasmenu.app.ui.design.bleed
import ru.nasmenu.app.ui.design.cardClickable
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.DocumentText
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.SafeLinks
import ru.nasmenu.core.domain.StatusTone
import ru.nasmenu.core.domain.title
import ru.nasmenu.core.domain.tone
import ru.nasmenu.core.model.Document
import ru.nasmenu.core.model.DocumentKind
import ru.nasmenu.core.model.DocumentParty

/** Документы: договоры и акты по сменам, счета, оферта. Акт подписывается здесь, любой документ открывается в PDF. */
@Composable
fun DocumentsScreen(state: MainTabsState) {
    val model = state.documents
    val app = state.app
    val scope = LocalAppScope.current
    val context = LocalContext.current
    LaunchedEffect(model) { model.load() }
    LaunchedEffect(model.externalUrl) {
        val url = model.externalUrl ?: return@LaunchedEffect
        model.externalUrl = null
        if (!openInBrowser(context, url)) model.notice = Notice("Не удалось открыть документ — установите браузер.", Notice.Style.ERROR)
    }
    GroundScreen(
        title = "Документы",
        onBack = { state.pop() },
        onRefresh = { model.load() },
        notice = model.notice,
        onNoticeDismiss = { model.notice = null },
        spacing = 12.dp,
    ) {
        if (app.me?.offer?.needsAcceptance == true) {
            item(key = "offer") {
                PaperCard {
                    SText("Примите оферту сервиса", TextRole.HEADLINE, color = Theme.colors.ink)
                    SText(DocumentText.OFFER_WHY, TextRole.CAPTION, color = Theme.colors.inkSoft)
                    SmenaButton("Посмотреть и принять", onClick = { app.offerPostponed = false; state.offerOpen = true },
                        kind = ButtonKind.PINK, icon = SIcons.document, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        if (model.awaiting > 0) {
            item(key = "awaiting") {
                InfoNote("${Format.count(model.awaiting, "акт ждёт", "акта ждут", "актов ждут")} вашей подписи.",
                    icon = SIcons.document, tone = StatusTone.ACCENT)
            }
        }
        item(key = "filters") {
            LazyRow(
                Modifier.bleed(Theme.gutter).semantics { contentDescription = "Вид документа" },
                contentPadding = PaddingValues(horizontal = Theme.gutter, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(DocumentText.filters, key = { it.first?.wire ?: "all" }) { (kind, title) ->
                    val selected = model.filter == kind
                    ChipButton(selected, onClick = { scope.launch { model.select(kind) } },
                        modifier = Modifier.semantics { this.selected = selected }) { ChipLabel(title) }
                }
            }
        }
        val error = model.errorMessage
        when {
            !model.loaded && error != null -> item(key = "error") { ErrorState(error) { model.load() } }
            !model.loaded -> item(key = "loading") { LoadingState() }
            model.items.isEmpty() -> item(key = "empty") {
                InfoNote(if (model.filter == null) DocumentText.EMPTY else "Таких документов пока нет.")
            }
            else -> {
                items(model.items, key = { "doc-${it.id}" }) { doc -> DocumentRow(doc) { model.opened = doc } }
                if (model.hasMore) {
                    item(key = "more") {
                        AsyncButton("Показать ещё", action = { model.loadMore() }, kind = ButtonKind.GHOST, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
    model.opened?.let { doc -> DocumentSheet(doc, model) { model.opened = null } }
}

@Composable
private fun DocumentRow(doc: Document, onClick: () -> Unit) {
    val c = Theme.colors
    PaperCard(Modifier.cardClickable("${DocumentText.kind(doc)} № ${doc.number}", onClick)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            Icon(SIcons.document, contentDescription = null, tint = c.inkSoft)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SText(doc.title, TextRole.HEADLINE, color = c.ink)
                doc.counterparty?.takeIf { it.isNotBlank() }?.let { SText(it, TextRole.CALLOUT, color = c.ink) }
                SText(DocumentText.subtitle(doc), TextRole.CAPTION, color = c.inkSoft)
            }
            StatusBadge(if (doc.canSign) "Подпишите" else DocumentText.status(doc), doc.status.tone)
        }
    }
}

/** Карточка документа: реквизиты, кто и как подписал, «Подписать» и «Открыть PDF». */
@Composable
private fun DocumentSheet(doc: Document, model: DocumentsModel, onDismiss: () -> Unit) {
    val c = Theme.colors
    SmenaSheet("${DocumentText.kind(doc)} № ${doc.number}", onDismiss = onDismiss) { _ ->
        SText(doc.title, TextRole.HEADLINE, color = c.ink)
        LeaderRow("Статус") { StatusBadge(DocumentText.status(doc), doc.status.tone) }
        if (doc.amount > 0) LeaderRow("Сумма", Format.money(doc.amount))
        doc.counterparty?.takeIf { it.isNotBlank() }?.let {
            LeaderRow(if (doc.kind == DocumentKind.INVOICE) "Получатель" else "Вторая сторона", it)
        }
        LeaderRow("Дата", Format.dateTime(doc.createdAt))
        if (doc.kind != DocumentKind.INVOICE) {
            DashedDivider()
            SText("Подписи", TextRole.CAPTION_BOLD, color = c.inkSoft, uppercase = true, tracking = 0.4f)
            val parties = when (doc.kind) {
                DocumentKind.OFFER -> doc.signatures.map { it.party }
                else -> listOf(DocumentParty.EMPLOYER, DocumentParty.WORKER)
            }
            parties.forEach { party ->
                val signature = doc.signature(party)
                Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (signature != null) SIcons.checkOutline else SIcons.hourglass, contentDescription = null,
                            tint = if (signature != null) c.positive else c.inkSoft)
                        SText(signature?.let { DocumentText.signer(party, it.signer) } ?: party.title, TextRole.BODY_BOLD, color = c.ink)
                    }
                    if (signature != null) {
                        SText(listOf(Format.dateTime(signature.signedAt), signature.how).filter { it.isNotBlank() }.joinToString(" · "),
                            TextRole.CAPTION, color = c.inkSoft)
                    } else {
                        SText(if (doc.status == ru.nasmenu.core.model.DocumentStatus.CANCELLED) "Не подписан" else "Ждёт подписи",
                            TextRole.CAPTION, color = c.inkSoft)
                    }
                }
            }
            if (doc.contentHash.isNotEmpty()) {
                SText("Контрольная сумма: ${doc.contentHash.take(16)}…", TextRole.CAPTION, color = c.inkSoft)
            }
        }
        if (doc.canSign) {
            InfoNote(DocumentText.SIGN_EXPLAINED, icon = SIcons.shield, tone = StatusTone.ACCENT)
            AsyncButton("Подписать", action = { model.sign(doc) }, kind = ButtonKind.PINK, icon = SIcons.verified,
                modifier = Modifier.fillMaxWidth())
        }
        AsyncButton(if (model.linkingId == doc.id) "Готовим PDF…" else "Открыть PDF", action = { model.openPdf(doc) },
            kind = if (doc.canSign) ButtonKind.OUTLINE else ButtonKind.INK, icon = SIcons.document, modifier = Modifier.fillMaxWidth())
    }
}

/**
 * Принятие оферты: коротко о главном, полный текст — в браузере, «Принимаю» — простая электронная подпись.
 * «Позже» скрывает лист до следующего запуска; без оферты сервер не даст записаться, опубликовать смену или выставить счёт.
 */
@Composable
fun OfferSheet(app: AppModel, apiBase: String, debugLinks: Boolean, onDismiss: () -> Unit) {
    val offer = app.me?.offer ?: return
    val context = LocalContext.current
    val c = Theme.colors
    val url = SafeLinks.documentUrl(offer.url.ifEmpty { app.meta?.documents?.offerUrl }, apiBase, allowHttp = debugLinks)
    SmenaSheet("Оферта сервиса", onDismiss = { app.offerPostponed = true; onDismiss() }) { handle ->
        SText("Редакция от ${offer.version.split("-").reversed().joinToString(".")}", TextRole.CAPTION, color = c.inkSoft)
        SText(DocumentText.OFFER_SUMMARY, TextRole.BODY, color = c.ink)
        InfoNote(DocumentText.OFFER_WHY, icon = SIcons.info)
        if (url != null) {
            SmenaButton("Читать полностью", onClick = {
                if (!openInBrowser(context, url)) app.notice = Notice("Не удалось открыть страницу — установите браузер.", Notice.Style.ERROR)
            }, kind = ButtonKind.OUTLINE, icon = SIcons.link, modifier = Modifier.fillMaxWidth())
        }
        AsyncButton("Принимаю условия", action = { if (app.acceptOffer()) handle.dismiss() }, kind = ButtonKind.PINK,
            icon = SIcons.verified, modifier = Modifier.fillMaxWidth())
        SmenaButton("Позже", onClick = { app.offerPostponed = true; handle.dismiss() }, kind = ButtonKind.GHOST,
            modifier = Modifier.fillMaxWidth())
    }
}

internal fun openInBrowser(context: Context, url: String): Boolean = Dial.open(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))
