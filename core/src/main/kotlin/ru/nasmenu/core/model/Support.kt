package ru.nasmenu.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.Instant

/** Статус обращения в поддержку. */
@Serializable
enum class SupportStatus(val wire: String) {
    /** Ждёт ответа поддержки. */
    @SerialName("open") OPEN("open"),
    /** Поддержка ответила. */
    @SerialName("answered") ANSWERED("answered"),
    @SerialName("closed") CLOSED("closed"),
}

@Serializable
enum class SupportAuthor {
    @SerialName("user") USER,
    @SerialName("support") SUPPORT,
}

@Serializable
data class SupportMessage(
    val id: Int,
    val author: SupportAuthor,
    val body: String,
    @Serializable(InstantSerializer::class) val createdAt: Instant,
)

/** Обращение в поддержку (`/api/v1/support/tickets`): тема, статус, переписка. */
@Serializable
data class SupportTicket(
    val id: Int,
    val topic: String = "other",
    val topicTitle: String = "",
    val subject: String = "",
    val status: SupportStatus,
    val statusTitle: String = "",
    /** Есть ответ поддержки, который пользователь ещё не открыл. */
    val unread: Boolean = false,
    val bookingId: Int? = null,
    @Serializable(InstantSerializer::class) val createdAt: Instant,
    @Serializable(InstantSerializer::class) val updatedAt: Instant,
    val lastMessage: SupportMessage? = null,
    /** Вся переписка — только в ответе на одно обращение. */
    val messages: List<SupportMessage> = emptyList(),
) {
    val isClosed: Boolean get() = status == SupportStatus.CLOSED
}

/** Обращения пользователя и сколько из них с непрочитанным ответом. */
data class SupportTickets(val items: List<SupportTicket>, val hasMore: Boolean, val unread: Int)

/** Автор обращения — для администратора. */
@Serializable
data class SupportUser(
    val id: Long,
    val name: String = "",
    val role: Role? = null,
    val phone: String? = null,
)

/** Обращение в админке: то же обращение и кто написал. */
data class AdminSupportTicket(val ticket: SupportTicket, val user: SupportUser)

/** Обращения для администратора и сколько всего ждут ответа. */
data class AdminSupportList(val items: List<AdminSupportTicket>, val open: Int)

@Serializable
data class SupportTopic(val code: String, val title: String)

/** Поддержка в `meta`: темы обращений, длина сообщения, контакт для связи вне приложения. */
@Serializable
data class SupportMeta(
    val topics: List<SupportTopic> = DEFAULT_TOPICS,
    val messageMin: Int = 10,
    val messageMax: Int = 2000,
    val contact: String = "",
) {
    companion object {
        val DEFAULT_TOPICS = listOf(
            SupportTopic("payment", "Оплата и выплаты"),
            SupportTopic("shift", "Смена и запись"),
            SupportTopic("documents", "Документы"),
            SupportTopic("account", "Аккаунт и вход"),
            SupportTopic("other", "Другое"),
        )
    }
}

/** На каких платформах сервер умеет слать пуши (настроены ключи APNs и FCM). */
@Serializable
data class PushMeta(val ios: Boolean = false, val android: Boolean = false, val rustore: Boolean = false) {
    /** Сервер умеет слать пуши этому провайдеру Android (`fcm` или `rustore`). */
    fun supports(provider: String): Boolean = if (provider == PushProvider.RUSTORE) rustore else android
}

/** Провайдеры пушей на Android: FCM (сервисы Google) и RuStore Push (устройства без Google). */
object PushProvider {
    const val FCM = "fcm"
    const val RUSTORE = "rustore"
}

/** Ответ `POST /api/v1/devices`. */
@Serializable
data class PushDevice(
    val platform: String,
    val environment: String = "production",
    val pushEnabled: Boolean = false,
    val provider: String = PushProvider.FCM,
)
