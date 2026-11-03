package ru.nasmenu.app.feature

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import ru.nasmenu.core.domain.SafeLinks
import ru.nasmenu.core.model.Document
import ru.nasmenu.core.model.DocumentKind
import ru.nasmenu.core.net.SmenaApi
import ru.nasmenu.core.net.userMessage

/**
 * Документы: оферта, договоры и акты по сменам, счета. Акт можно подписать в приложении,
 * любой документ — открыть в PDF: сервер выдаёт короткоживущую ссылку, экран открывает её в браузере ([externalUrl]).
 *
 * @param apiBase адрес API: ссылки на PDF и оферту должны вести на него.
 * @param onChanged после подписи — обновить профиль (счётчик актов на подпись).
 */
class DocumentsModel(
    private val api: SmenaApi,
    private val apiBase: String,
    private val debugLinks: Boolean = false,
    private val onChanged: suspend () -> Unit = {},
) {
    val items = mutableStateListOf<Document>()
    var filter: DocumentKind? by mutableStateOf(null)
        private set
    var hasMore by mutableStateOf(false)
        private set
    var awaiting by mutableStateOf(0)
        private set
    var isLoading by mutableStateOf(false)
        private set
    var loaded by mutableStateOf(false)
        private set
    var errorMessage: String? by mutableStateOf(null)
        private set
    var notice: Notice? by mutableStateOf(null)
    /** Открытый документ (лист с подписями и действиями). */
    var opened: Document? by mutableStateOf(null)
    /** PDF или текст оферты — экран открывает ссылку в браузере и сбрасывает. */
    var externalUrl: String? by mutableStateOf(null)
    /** Документ, для которого запрашивается ссылка на PDF. */
    var linkingId: Int? by mutableStateOf(null)
        private set

    suspend fun load() {
        isLoading = true
        errorMessage = null
        try {
            val page = attempt({ api.documents(filter, 0, PAGE) }) { errorMessage = it.userMessage } ?: return
            items.clear()
            items.addAll(page.items)
            hasMore = page.hasMore
            awaiting = page.awaiting
            loaded = true
            opened = opened?.let { o -> page.items.firstOrNull { it.id == o.id } ?: o }
        } finally {
            isLoading = false
        }
    }

    suspend fun select(kind: DocumentKind?) {
        if (kind == filter && loaded) return
        filter = kind
        load()
    }

    suspend fun loadMore() {
        if (!hasMore) return
        val page = attempt({ api.documents(filter, items.size, PAGE) }) { notice = Notice.error(it) } ?: return
        val known = items.map { it.id }.toSet()
        items.addAll(page.items.filter { it.id !in known })
        hasMore = page.hasMore
        awaiting = page.awaiting
    }

    /** Подписать акт. `true` — подписан. */
    suspend fun sign(doc: Document): Boolean {
        if (!doc.canSign) return false
        val signed = attempt({ api.signDocument(doc.id) }) { notice = Notice.error(it) } ?: return false
        replace(signed)
        opened = signed
        awaiting = (awaiting - 1).coerceAtLeast(0)
        notice = Notice("${signed.kindTitle.ifEmpty { "Документ" }} № ${signed.number} подписан.")
        onChanged()
        return true
    }

    /** PDF документа: короткоживущая ссылка с сервера → браузер. */
    suspend fun openPdf(doc: Document) = openPdf(doc.id)

    suspend fun openPdf(documentId: Int) {
        if (linkingId != null) return
        linkingId = documentId
        try {
            val link = attempt({ api.documentLink(documentId) }) { notice = Notice.error(it) } ?: return
            val url = SafeLinks.documentUrl(link.url, apiBase, allowHttp = debugLinks)
            if (url == null) {
                notice = Notice("Сервер вернул некорректную ссылку на документ. Обратитесь в поддержку.", Notice.Style.ERROR)
                return
            }
            externalUrl = url
        } finally {
            linkingId = null
        }
    }

    private fun replace(doc: Document) {
        val index = items.indexOfFirst { it.id == doc.id }
        if (index >= 0) items[index] = doc
    }

    companion object {
        const val PAGE = 50
    }
}
