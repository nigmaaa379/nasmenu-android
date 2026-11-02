package ru.nasmenu.core.net

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import ru.nasmenu.core.model.*
import java.net.URLEncoder
import java.time.Instant

/**
 * HTTP-клиент API бота (`/api/v1`). Токен хранится в [TokenStore],
 * при ответе 401 сессия очищается и вызывается [onUnauthorized].
 */
class SmenaClient(
    private val baseUrl: String,
    private val tokens: TokenStore,
    private val transport: HttpTransport = OkHttpTransport(),
    private val now: () -> Instant = Instant::now,
    private val onUnauthorized: suspend () -> Unit = {},
) : SmenaApi {
    private val json = SmenaJson.json

    // Вход

    override suspend fun startLogin(): LoginStart = send("POST", "/auth/logins", authorized = false, ser = LoginStart.serializer())

    override suspend fun pollLogin(id: String, secret: String): LoginPoll {
        val response = raw("POST", "/auth/logins/${segment(id)}/session",
            body = buildJsonObject { put("secret", secret) }, authorized = false)
        if (response.status == 202) return LoginPoll.Pending
        val token = decode(response, SessionToken.serializer())
        tokens.save(token)
        return LoginPoll.Approved(token)
    }

    override suspend fun hasSession(): Boolean = validToken() != null

    /**
     * Выход всегда завершается локально; отзыв токена на сервере — по возможности.
     * Токен стирается и при ошибке сети, и при отмене корутины (уход с экрана во время запроса).
     */
    override suspend fun logout() {
        try {
            if (validToken() != null) {
                try {
                    raw("DELETE", "/auth/session", authorized = true, reportsUnauthorized = false)
                } catch (e: ApiError) {
                    // Сервер недоступен или сессия уже отозвана — локальный выход важнее.
                }
            }
        } finally {
            withContext(NonCancellable) { tokens.clear() }
        }
    }

    // Профиль

    override suspend fun meta(): Meta = send("GET", "/meta", authorized = false, ser = Meta.serializer())
    override suspend fun me(): Me = send("GET", "/me", ser = Me.serializer())

    override suspend fun registerWorker(registration: WorkerRegistration): Me =
        send("POST", "/me/registration", body = json.encodeToJsonElement(WorkerRegistration.serializer(), registration), ser = Me.serializer())

    override suspend fun registerEmployer(registration: EmployerRegistration): Me =
        send("POST", "/me/registration", body = json.encodeToJsonElement(EmployerRegistration.serializer(), registration), ser = Me.serializer())

    override suspend fun updateProfile(update: ProfileUpdate): Me =
        send("PATCH", "/me", body = json.encodeToJsonElement(ProfileUpdate.serializer(), update), ser = Me.serializer())

    override suspend fun deleteAccount() {
        raw("DELETE", "/me")
        tokens.clear()
    }

    // Смены

    override suspend fun shifts(city: String?, category: String?, limit: Int, offset: Int): Page<Shift> {
        val query = buildList {
            add("limit" to limit.toString()); add("offset" to offset.toString())
            city?.let { add("city" to it) }
            category?.let { add("category" to it) }
        }
        val response = raw("GET", "/shifts", query = query)
        val root = parse(response)
        val items = decodeElement(root["data"], ListSerializer(Shift.serializer()))
        val meta = root["meta"]?.let { decodeElement(it, ListMeta.serializer()) }
        return Page(items, meta?.hasMore ?: false, meta?.offset ?: offset)
    }

    override suspend fun shift(id: Int): ShiftDetail {
        val data = dataObject(raw("GET", "/shifts/$id"))
        return ShiftDetail(
            shift = decodeElement(data, Shift.serializer()),
            myBooking = data["my_booking"]?.takeIf { it !is kotlinx.serialization.json.JsonNull }
                ?.let { decodeElement(it, BookingRecord.serializer()) },
        )
    }

    override suspend fun createShift(draft: ShiftDraft): Shift =
        send("POST", "/shifts", body = json.encodeToJsonElement(ShiftDraft.serializer(), draft), ser = Shift.serializer())

    override suspend fun cancelShift(id: Int): ShiftCancellation = send("POST", "/shifts/$id/cancel", ser = ShiftCancellation.serializer())

    override suspend fun myShifts(includePast: Boolean): List<Shift> =
        send("GET", "/me/shifts", query = listOf("include_past" to includePast.toString()), ser = ListSerializer(Shift.serializer()))

    override suspend fun roster(shiftId: Int): List<RosterEntry> =
        send("GET", "/shifts/$shiftId/bookings", ser = ListSerializer(RosterEntry.serializer()))

    // Записи

    override suspend fun book(shiftId: Int): Booking = booking(dataObject(raw("POST", "/shifts/$shiftId/bookings")))

    override suspend fun myBookings(scope: BookingScope, limit: Int): List<Booking> {
        val root = parse(raw("GET", "/me/bookings", query = listOf("scope" to scope.wire, "limit" to limit.toString())))
        return decodeElement(root["data"], ListSerializer(JsonObject.serializer())).map(::booking)
    }

    override suspend fun cancelBooking(id: Int): BookingCancellation {
        val wire = decodeElement(dataObject(raw("POST", "/bookings/$id/cancel")), CancellationWire.serializer())
        return BookingCancellation(
            booking = booking(wire.booking),
            late = wire.late,
            strikes = wire.strikes,
            maxStrikes = wire.maxStrikes,
            blocked = wire.blocked,
        )
    }

    override suspend fun checkIn(bookingId: Int, proof: CheckInProof): Booking {
        val body = when (proof) {
            is CheckInProof.Location -> buildJsonObject { put("lat", proof.lat); put("lon", proof.lon) }
            is CheckInProof.Code -> buildJsonObject { put("code", proof.code) }
        }
        return booking(dataObject(raw("POST", "/bookings/$bookingId/check-in", body = body)))
    }

    override suspend fun checkOut(bookingId: Int): Booking = booking(dataObject(raw("POST", "/bookings/$bookingId/check-out")))
    override suspend fun confirm(bookingId: Int): BookingRecord = send("POST", "/bookings/$bookingId/confirm", ser = BookingRecord.serializer())
    override suspend fun markNoShow(bookingId: Int): BookingRecord = send("POST", "/bookings/$bookingId/no-show", ser = BookingRecord.serializer())

    override suspend fun rate(bookingId: Int, score: Int): RatingResult =
        send("POST", "/bookings/$bookingId/ratings", body = buildJsonObject { put("score", score) }, ser = RatingResult.serializer())

    override suspend fun earnings(): Earnings = send("GET", "/me/earnings", ser = Earnings.serializer())

    // Безопасная сделка

    override suspend fun funding(shiftId: Int): FundingState = fundingState(dataObject(raw("GET", "/shifts/$shiftId/funding")))

    override suspend fun startFunding(shiftId: Int): FundingState =
        fundingState(dataObject(raw("POST", "/shifts/$shiftId/funding")))

    override suspend fun openDispute(bookingId: Int, reason: String, comment: String): DisputeOpened =
        send("POST", "/bookings/$bookingId/dispute",
            body = buildJsonObject { put("reason", reason); put("comment", comment) }, ser = DisputeOpened.serializer())

    private fun fundingState(data: JsonObject): FundingState = FundingState(
        funding = decodeElement(data, Funding.serializer()),
        shift = decodeElement(data["shift"], Shift.serializer()),
    )

    // Администратор

    override suspend fun adminStats(): AdminStats {
        val data = dataObject(raw("GET", "/admin/stats"))
        // Ключи словарей могут прийти в любом регистре — нормализуем, как в iOS.
        val normalized = JsonObject(data.mapKeys { (k, _) -> k.lowercase() })
        return decodeElement(normalized, AdminStats.serializer())
    }

    override suspend fun pendingEmployers(): List<AdminUser> =
        send("GET", "/admin/employers", query = listOf("status" to "pending"), ser = ListSerializer(AdminUser.serializer()))

    override suspend fun verifyEmployer(id: Long): AdminUser = send("POST", "/admin/employers/$id/verify", ser = AdminUser.serializer())
    override suspend fun rejectEmployer(id: Long): AdminUser = send("POST", "/admin/employers/$id/reject", ser = AdminUser.serializer())

    override suspend fun setBlocked(userId: Long, blocked: Boolean): AdminUser =
        send("POST", "/admin/users/$userId/${if (blocked) "block" else "unblock"}", ser = AdminUser.serializer())

    override suspend fun pendingPayouts(): PendingPayouts {
        val root = parse(raw("GET", "/admin/payouts", query = listOf("status" to "pending")))
        val items = decodeElement(root["data"], ListSerializer(AdminPayout.serializer()))
        val meta = root["meta"]?.let { decodeElement(it, ListMeta.serializer()) }
        return PendingPayouts(items, meta?.count ?: items.size, meta?.total ?: items.sumOf { it.amount })
    }

    override suspend fun markPayoutPaid(id: Int): AdminPayout = send("POST", "/admin/payouts/$id/mark-paid", ser = AdminPayout.serializer())

    override suspend fun adminDisputes(scope: DisputeScope): AdminDisputes {
        val root = parse(raw("GET", "/admin/disputes", query = listOf("status" to scope.wire)))
        val items = decodeElement(root["data"], ListSerializer(JsonObject.serializer())).map(::adminDispute)
        val open = root["meta"]?.let { decodeElement(it, ListMeta.serializer()) }?.open
        return AdminDisputes(items, open ?: items.count { it.dispute.status == DisputeStatus.OPEN })
    }

    override suspend fun resolveDispute(id: Int, workerAmount: Int, comment: String): AdminDispute =
        adminDispute(dataObject(raw("POST", "/admin/disputes/$id/resolve",
            body = buildJsonObject { put("worker_amount", workerAmount); put("comment", comment) })))

    private fun adminDispute(obj: JsonObject): AdminDispute {
        val dispute = decodeElement(obj, Dispute.serializer())
        val parts = decodeElement(obj, AdminDisputeParts.serializer())
        return AdminDispute(dispute, parts.booking, parts.shift, parts.worker, parts.employer)
    }

    // Транспорт

    private suspend fun <T> send(
        method: String,
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        body: JsonElement? = null,
        authorized: Boolean = true,
        ser: KSerializer<T>,
    ): T = decode(raw(method, path, query, body, authorized), ser)

    private suspend fun raw(
        method: String,
        path: String,
        query: List<Pair<String, String>> = emptyList(),
        body: JsonElement? = null,
        authorized: Boolean = true,
        reportsUnauthorized: Boolean = true,
    ): HttpResponse {
        val headers = mutableMapOf("Accept" to "application/json")
        var bytes: ByteArray? = null
        if (body != null) {
            bytes = body.toString().toByteArray(Charsets.UTF_8)
            headers["Content-Type"] = "application/json; charset=utf-8"
        }
        if (authorized) {
            val token = validToken()
            if (token == null) {
                if (reportsUnauthorized) onUnauthorized()
                throw ApiError.Server(401, "unauthorized", "Войдите заново.")
            }
            headers["Authorization"] = "Bearer ${token.accessToken}"
        }
        val response = transport.send(HttpRequest(method, url(path, query), headers, bytes))
        if (response.status !in 200..299) {
            val error = serverError(response)
            if (authorized && error.isUnauthorized) {
                tokens.clear()
                if (reportsUnauthorized) onUnauthorized()
            }
            throw error
        }
        return response
    }

    private suspend fun validToken(): SessionToken? {
        val token = tokens.load() ?: return null
        if (!token.expiresAt.isAfter(now())) {
            tokens.clear()
            return null
        }
        return token
    }

    private fun url(path: String, query: List<Pair<String, String>>): String {
        val base = baseUrl.trimEnd('/')
        val q = if (query.isEmpty()) "" else "?" + query.joinToString("&") { (k, v) -> "${enc(k)}=${enc(v)}" }
        return "$base/api/v1$path$q"
    }

    private fun enc(v: String) = URLEncoder.encode(v, "UTF-8").replace("+", "%20")

    private fun booking(obj: JsonObject): Booking = Booking(
        record = decodeElement(obj, BookingRecord.serializer()),
        shift = decodeElement(obj["shift"] ?: throw ApiError.Decoding("в записи нет поля shift"), Shift.serializer()),
        employerPhone = (obj["employer_phone"] as? JsonPrimitive)?.takeIf { it.isString }?.content,
    )

    private fun parse(response: HttpResponse): JsonObject = try {
        json.parseToJsonElement(response.text).jsonObject
    } catch (e: Exception) {
        throw ApiError.Decoding(e.toString())
    }

    private fun dataObject(response: HttpResponse): JsonObject =
        parse(response)["data"] as? JsonObject ?: throw ApiError.Decoding("поле data — не объект")

    private fun <T> decode(response: HttpResponse, ser: KSerializer<T>): T = decodeElement(parse(response)["data"], ser)

    private fun <T> decodeElement(element: JsonElement?, ser: KSerializer<T>): T = try {
        json.decodeFromJsonElement(ser, element ?: throw SerializationException("нет поля data"))
    } catch (e: ApiError) {
        throw e
    } catch (e: Exception) {
        throw ApiError.Decoding(e.toString())
    }

    companion object {
        /** Экранирует идентификатор для пути (ID входа приходит с сервера, но доверять ему вслепую не стоит). */
        fun segment(value: String): String = value.filter { it.isLetterOrDigit() && it.code < 128 || it == '-' || it == '_' }

        fun serverError(response: HttpResponse): ApiError.Server {
            val env = try {
                SmenaJson.json.decodeFromString(ErrorEnvelope.serializer(), response.text)
            } catch (e: Exception) {
                null // не конверт ошибки API (прокси, HTML-страница) — сообщение по коду ответа
            }
            if (env != null) {
                return ApiError.Server(response.status, env.error.code, env.error.message, env.error.details ?: emptyList())
            }
            val message = when {
                response.status == 401 -> "Войдите заново."
                response.status == 429 -> "Слишком много запросов. Подождите минуту."
                response.status >= 500 -> "Сервер временно недоступен. Попробуйте позже."
                else -> "Запрос не выполнен (код ${response.status})."
            }
            return ApiError.Server(response.status, "http_${response.status}", message)
        }
    }
}

/** Ответ `POST /bookings/{id}/cancel`: все поля обязательны — неполный ответ даёт [ApiError.Decoding]. */
@Serializable
private class CancellationWire(
    val booking: JsonObject,
    val late: Boolean,
    val strikes: Int,
    val maxStrikes: Int,
    val blocked: Boolean,
)
