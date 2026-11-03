package ru.nasmenu.core.net

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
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
 * HTTP-клиент API бота (`/api/v1`). Токен хранится в [TokenStore].
 * Истёкший access-токен продлевается refresh-токеном (один запрос продления на все параллельные вызовы);
 * если продлить нельзя — сессия очищается и вызывается [onUnauthorized].
 */
class SmenaClient(
    private val baseUrl: String,
    private val tokens: TokenStore,
    private val transport: HttpTransport = OkHttpTransport(),
    private val now: () -> Instant = Instant::now,
    private val onUnauthorized: suspend () -> Unit = {},
) : SmenaApi {
    private val json = SmenaJson.json
    private val refreshLock = Mutex()

    // Вход

    override suspend fun startLogin(): LoginStart = send("POST", "/auth/logins", authorized = false, ser = LoginStart.serializer())

    override suspend fun pollLogin(id: String, secret: String, code: String?): LoginPoll {
        val response = raw("POST", "/auth/logins/${segment(id)}/session",
            body = buildJsonObject {
                put("secret", secret)
                if (code != null) put("code", code)
            }, authorized = false)
        if (response.status == 202) return LoginPoll.Pending
        val data = dataObject(response)
        if ((data["status"] as? JsonPrimitive)?.content == "linked") {
            return LoginPoll.Linked(decodeElement(data["identity"], Identity.serializer()))
        }
        val token = decodeElement(data, SessionToken.serializer())
        tokens.save(token)
        return LoginPoll.Approved(token)
    }

    override suspend fun startOtp(channel: OtpChannel, destination: String): OtpChallenge =
        send("POST", "/auth/otp", body = otpBody(channel, destination), authorized = false, ser = OtpChallenge.serializer())

    override suspend fun verifyOtp(id: String, code: String): SessionToken {
        val token = send("POST", "/auth/otp/${segment(id)}/session", body = buildJsonObject { put("code", code) },
            authorized = false, ser = SessionToken.serializer())
        tokens.save(token)
        return token
    }

    override suspend fun startOAuth(provider: String): OAuthStart =
        send("POST", "/auth/oauth/${segment(provider)}", authorized = false, ser = OAuthStart.serializer())

    /** Сессия есть, если access-токен действует или его можно продлить (без запроса к серверу). */
    override suspend fun hasSession(): Boolean {
        val token = tokens.load() ?: return false
        if (token.isValid(now()) || token.canRefresh(now())) return true
        tokens.clear()
        return false
    }

    /**
     * Выход всегда завершается локально; отзыв токена на сервере — по возможности.
     * Токен стирается и при ошибке сети, и при отмене корутины (уход с экрана во время запроса).
     */
    override suspend fun logout() {
        try {
            if (hasSession()) {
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

    override suspend fun checkTaxStatus(inn: String?): Me =
        send("POST", "/me/tax-check", body = json.encodeToJsonElement(TaxCheckRequest.serializer(), TaxCheckRequest(inn)), ser = Me.serializer())

    override suspend fun company(): Company = send("GET", "/me/company", ser = Company.serializer())

    override suspend fun updateCompany(requisites: CompanyRequisites): Me =
        send("PUT", "/me/company", body = json.encodeToJsonElement(CompanyRequisites.serializer(), requisites), ser = Me.serializer())

    override suspend fun lookupCompany(inn: String): CompanyLookup =
        send("GET", "/lookup/company", query = listOf("inn" to inn), ser = CompanyLookup.serializer())

    override suspend fun lookupBank(bik: String): BankLookup =
        send("GET", "/lookup/bank", query = listOf("bik" to bik), ser = BankLookup.serializer())

    // Способы входа

    override suspend fun linkTelegram(): LoginStart = send("POST", "/me/identities/telegram", ser = LoginStart.serializer())

    override suspend fun linkOAuth(provider: String): OAuthStart =
        send("POST", "/me/identities/oauth/${segment(provider)}", ser = OAuthStart.serializer())

    override suspend fun linkOtp(channel: OtpChannel, destination: String): OtpChallenge =
        send("POST", "/me/identities/otp", body = otpBody(channel, destination), ser = OtpChallenge.serializer())

    override suspend fun confirmLinkOtp(id: String, code: String): Identity {
        val data = dataObject(raw("POST", "/me/identities/otp/${segment(id)}", body = buildJsonObject { put("code", code) }))
        return decodeElement(data["identity"], Identity.serializer())
    }

    override suspend fun unlinkIdentity(id: Long) {
        raw("DELETE", "/me/identities/$id")
    }

    private fun otpBody(channel: OtpChannel, destination: String) = buildJsonObject {
        put("channel", channel.wire)
        put("destination", destination)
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

    override suspend fun startFunding(shiftId: Int, source: FundingSource, methodId: Int?): FundingState {
        val body = if (source == FundingSource.CHECKOUT && methodId == null) null else buildJsonObject {
            put("source", source.wire)
            if (methodId != null) put("method_id", methodId)
        }
        return fundingState(dataObject(raw("POST", "/shifts/$shiftId/funding", body = body)))
    }

    override suspend fun openDispute(bookingId: Int, reason: String, comment: String): DisputeOpened =
        send("POST", "/bookings/$bookingId/dispute",
            body = buildJsonObject { put("reason", reason); put("comment", comment) }, ser = DisputeOpened.serializer())

    // Кошелёк

    override suspend fun wallet(): Wallet = send("GET", "/wallet", ser = Wallet.serializer())

    override suspend fun walletTransactions(offset: Int, limit: Int): Page<WalletTransaction> {
        val root = parse(raw("GET", "/wallet/transactions", query = listOf("offset" to offset.toString(), "limit" to limit.toString())))
        val items = decodeElement(root["data"], ListSerializer(WalletTransaction.serializer()))
        val meta = root["meta"]?.let { decodeElement(it, ListMeta.serializer()) }
        return Page(items, meta?.hasMore ?: false, meta?.offset ?: offset)
    }

    // Документы

    override suspend fun documents(kind: DocumentKind?, offset: Int, limit: Int): DocumentList {
        val query = buildList {
            if (kind != null) add("kind" to kind.wire)
            add("offset" to offset.toString())
            add("limit" to limit.toString())
        }
        val root = parse(raw("GET", "/documents", query = query))
        val items = decodeElement(root["data"], ListSerializer(Document.serializer()))
        val meta = root["meta"]?.let { decodeElement(it, DocumentsListMeta.serializer()) }
        return DocumentList(items, meta?.hasMore ?: false, meta?.awaiting ?: 0)
    }

    override suspend fun document(id: Int): Document = send("GET", "/documents/$id", ser = Document.serializer())

    override suspend fun signDocument(id: Int): Document = send("POST", "/documents/$id/sign", ser = Document.serializer())

    override suspend fun documentLink(id: Int): DocumentLink = send("POST", "/documents/$id/link", ser = DocumentLink.serializer())

    override suspend fun acceptOffer(version: String): OfferAcceptance =
        send("POST", "/legal/offer/accept", body = buildJsonObject { put("version", version) }, ser = OfferAcceptance.serializer())

    override suspend fun sbpBanks(): List<String> = send("GET", "/wallet/sbp-banks", ser = ListSerializer(String.serializer()))

    override suspend fun addSbpPayout(phone: String, bank: String): PaymentMethod =
        send("POST", "/wallet/payout-methods/sbp", body = buildJsonObject { put("phone", phone); put("bank", bank) },
            ser = PaymentMethod.serializer())

    override suspend fun startPayoutCard(): CardLink = send("POST", "/wallet/payout-methods/card", ser = CardLink.serializer())

    override suspend fun startCardBinding(): PaymentMethod = send("POST", "/wallet/cards", ser = PaymentMethod.serializer())

    override suspend fun setDefaultMethod(id: Int): PaymentMethod =
        send("POST", "/wallet/methods/$id/default", ser = PaymentMethod.serializer())

    override suspend fun removeMethod(id: Int) {
        raw("DELETE", "/wallet/methods/$id")
    }

    override suspend fun createTopup(amount: Int): Topup =
        send("POST", "/wallet/topups", body = buildJsonObject { put("amount", amount) }, ser = Topup.serializer())

    override suspend fun cancelTopup(id: Int): Topup = send("DELETE", "/wallet/topups/$id", ser = Topup.serializer())

    // Тарифы и своя команда

    override suspend fun tariffs(): TariffsState = send("GET", "/tariffs", ser = TariffsState.serializer())

    override suspend fun previewTariff(code: String, points: Int): TariffPreview =
        send("POST", "/tariffs/preview", body = tariffBody(code, points), ser = TariffPreview.serializer())

    override suspend fun changeTariff(code: String, points: Int): TariffsState =
        send("POST", "/tariff", body = tariffBody(code, points), ser = TariffsState.serializer())

    override suspend fun setAutopay(enabled: Boolean, methodId: Int?): TariffsState =
        send("POST", "/tariffs/autopay", body = buildJsonObject {
            put("enabled", enabled)
            if (methodId != null) put("method_id", methodId)
        }, ser = TariffsState.serializer())

    override suspend fun quoteShift(draft: ShiftDraft): ShiftQuote =
        send("POST", "/shifts/quote", body = buildJsonObject {
            put("pay", draft.pay)
            put("slots", draft.slots)
            put("guarantee", draft.guarantee)
            put("urgent", draft.urgent)
            put("insurance", draft.insurance)
            put("audience", draft.audience)
        }, ser = ShiftQuote.serializer())

    override suspend fun team(): Team = send("GET", "/team", ser = Team.serializer())

    override suspend fun regenerateTeamCode(): Team = send("POST", "/team/code", ser = Team.serializer())

    override suspend fun removeTeamMember(workerId: Long): Team = send("DELETE", "/team/$workerId", ser = Team.serializer())

    override suspend fun offerHire(workerId: Long, message: String): HireOffer =
        send("POST", "/team/$workerId/hire", body = buildJsonObject { if (message.isNotBlank()) put("message", message) },
            ser = HireOffer.serializer())

    override suspend fun cancelHireOffer(id: Int): HireOffer = send("POST", "/hire-offers/$id/cancel", ser = HireOffer.serializer())

    override suspend fun myTeams(): List<WorkerTeam> = send("GET", "/teams", ser = ListSerializer(WorkerTeam.serializer()))

    override suspend fun joinTeam(code: String): TeamJoin =
        send("POST", "/teams/join", body = buildJsonObject { put("code", code.trim()) }, ser = TeamJoin.serializer())

    override suspend fun leaveTeam(employerId: Long): List<WorkerTeam> =
        send("DELETE", "/teams/$employerId", ser = ListSerializer(WorkerTeam.serializer()))

    override suspend fun hireOffers(): List<HireOffer> = send("GET", "/hire-offers", ser = ListSerializer(HireOffer.serializer()))

    override suspend fun decideHireOffer(id: Int, accept: Boolean): HireOffer =
        send("POST", "/hire-offers/$id/${if (accept) "accept" else "decline"}", ser = HireOffer.serializer())

    override suspend fun myLevel(): WorkerLevel = send("GET", "/me/level", ser = WorkerLevel.serializer())

    override suspend fun instantPayout(payoutId: Int): Payout = send("POST", "/payouts/$payoutId/instant", ser = Payout.serializer())

    private fun tariffBody(code: String, points: Int) = buildJsonObject {
        put("tariff", code)
        put("points", points.coerceAtLeast(1))
    }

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

    override suspend fun adminTopups(status: TopupStatus): List<Topup> =
        send("GET", "/admin/topups", query = listOf("status" to status.wire),
            ser = ListSerializer(Topup.serializer()))

    override suspend fun confirmTopup(id: Int, bankRef: String): Topup =
        send("POST", "/admin/topups/$id/confirm", body = buildJsonObject { if (bankRef.isNotBlank()) put("bank_ref", bankRef.trim()) },
            ser = Topup.serializer())

    // Уведомления и поддержка

    override suspend fun registerDevice(token: String, environment: String, appVersion: String, provider: String): PushDevice =
        send("POST", "/devices", body = buildJsonObject {
            put("platform", "android")
            put("token", token)
            put("environment", environment)
            put("provider", provider)
            if (appVersion.isNotBlank()) put("app_version", appVersion.take(40))
        }, ser = PushDevice.serializer())

    override suspend fun unregisterDevice(token: String) {
        raw("DELETE", "/devices/${pathEncoded(token)}", reportsUnauthorized = false)
    }

    /** С сессией — отчёт привязывается к пользователю; без неё (или с истёкшей) уходит анонимно. */
    override suspend fun reportCrash(report: CrashReport): CrashAck {
        val body = buildJsonObject {
            put("platform", report.platform)
            put("kind", report.kind)
            put("title", report.title)
            put("message", report.message)
            put("stack", report.stack)
            put("app_version", report.appVersion)
            put("os_version", report.osVersion)
            put("device", report.device)
        }
        val signedIn = tokens.load()?.isValid(now()) == true
        return decode(raw("POST", "/crashes", body = body, authorized = signedIn, reportsUnauthorized = false), CrashAck.serializer())
    }

    override suspend fun supportTickets(offset: Int, limit: Int): SupportTickets {
        val root = parse(raw("GET", "/support/tickets", query = listOf("offset" to offset.toString(), "limit" to limit.toString())))
        val items = decodeElement(root["data"], ListSerializer(SupportTicket.serializer()))
        val meta = root["meta"]?.let { decodeElement(it, SupportListMeta.serializer()) }
        return SupportTickets(items, meta?.hasMore ?: false, meta?.unread ?: items.count { it.unread })
    }

    override suspend fun supportTicket(id: Int): SupportTicket = send("GET", "/support/tickets/$id", ser = SupportTicket.serializer())

    override suspend fun createSupportTicket(topic: String, message: String, subject: String, bookingId: Int?): SupportTicket =
        send("POST", "/support/tickets", body = buildJsonObject {
            put("topic", topic)
            put("message", message)
            if (subject.isNotBlank()) put("subject", subject.trim())
            if (bookingId != null) put("booking_id", bookingId)
        }, ser = SupportTicket.serializer())

    override suspend fun replySupport(id: Int, message: String): SupportTicket =
        send("POST", "/support/tickets/$id/messages", body = buildJsonObject { put("message", message) }, ser = SupportTicket.serializer())

    override suspend fun closeSupportTicket(id: Int): SupportTicket =
        send("POST", "/support/tickets/$id/close", ser = SupportTicket.serializer())

    override suspend fun adminSupport(status: SupportStatus?): AdminSupportList {
        val root = parse(raw("GET", "/admin/support", query = listOf("status" to (status?.wire ?: "all"))))
        val items = (root["data"] as? kotlinx.serialization.json.JsonArray).orEmpty().map { adminTicket(it.jsonObject) }
        val meta = root["meta"]?.let { decodeElement(it, ListMeta.serializer()) }
        return AdminSupportList(items, meta?.open ?: items.count { it.ticket.status == SupportStatus.OPEN })
    }

    override suspend fun adminSupportTicket(id: Int): AdminSupportTicket = adminTicket(parse(raw("GET", "/admin/support/$id")))

    override suspend fun adminReplySupport(id: Int, message: String): AdminSupportTicket =
        adminTicket(parse(raw("POST", "/admin/support/$id/reply", body = buildJsonObject { put("message", message) })))

    override suspend fun adminCloseSupport(id: Int): AdminSupportTicket = adminTicket(parse(raw("POST", "/admin/support/$id/close")))

    /** Ответ с конвертом `data` или сам объект обращения. */
    private fun adminTicket(root: JsonObject): AdminSupportTicket {
        val obj = (root["data"] as? JsonObject) ?: root
        val ticket = decodeElement(obj, SupportTicket.serializer())
        val user = obj["user"]?.let { decodeElement(it, SupportUser.serializer()) } ?: SupportUser(0)
        return AdminSupportTicket(ticket, user)
    }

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
        fun request(token: SessionToken?): HttpRequest {
            val all = if (token != null) headers + ("Authorization" to "Bearer ${token.accessToken}") else headers
            return HttpRequest(method, url(path, query), all, bytes)
        }
        if (!authorized) {
            val response = transport.send(request(null))
            if (response.status !in 200..299) throw serverError(response)
            return response
        }
        val token = currentToken()
        if (token == null) {
            if (reportsUnauthorized) onUnauthorized()
            throw ApiError.Server(401, "unauthorized", "Войдите заново.")
        }
        var response = transport.send(request(token))
        if (response.status == 401) {
            // Токен отозван или часы телефона отстают — пробуем продлить один раз и повторить запрос.
            val fresh = refreshed(token, force = true)
            if (fresh != null) response = transport.send(request(fresh))
        }
        if (response.status !in 200..299) {
            val error = serverError(response)
            if (error.isUnauthorized) {
                tokens.clear()
                if (reportsUnauthorized) onUnauthorized()
            }
            throw error
        }
        return response
    }

    /** Действующий токен; истёкший продлевается. `null` — сессии нет. */
    private suspend fun currentToken(): SessionToken? {
        val token = tokens.load() ?: return null
        if (token.isValid(now())) return token
        return refreshed(token, force = false)
    }

    /**
     * Продление сессии. Параллельные запросы ждут одно продление: refresh-токен одноразовый,
     * а повтор старого токена сервер считает кражей и отзывает сессию.
     * Сетевая ошибка пробрасывается и не стирает сессию — продлить можно позже.
     */
    private suspend fun refreshed(stale: SessionToken, force: Boolean): SessionToken? = refreshLock.withLock {
        val current = tokens.load() ?: return@withLock null
        // Пока ждали блокировку, другой запрос уже продлил сессию.
        if (current.accessToken != stale.accessToken && current.isValid(now())) return@withLock current
        if (!force && current.isValid(now())) return@withLock current
        val refreshToken = current.refreshToken
        if (refreshToken == null || !current.canRefresh(now())) {
            tokens.clear()
            return@withLock null
        }
        // Не отменяем на середине: сервер уже мог выдать новую пару — её нужно сохранить.
        withContext(NonCancellable) { exchangeRefresh(refreshToken) }
    }

    private suspend fun exchangeRefresh(refreshToken: String): SessionToken? {
        val body = buildJsonObject { put("refresh_token", refreshToken) }.toString().toByteArray(Charsets.UTF_8)
        val response = transport.send(HttpRequest("POST", url("/auth/refresh", emptyList()),
            mapOf("Accept" to "application/json", "Content-Type" to "application/json; charset=utf-8"), body))
        return when {
            response.status in 200..299 -> decode(response, SessionToken.serializer()).also { tokens.save(it) }
            response.status == 401 -> {
                tokens.clear()
                null
            }
            else -> throw serverError(response)
        }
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
        contactsOpenAt = (obj["contacts_open_at"] as? JsonPrimitive)?.takeIf { it.isString }
            ?.let { runCatching { InstantSerializer.parse(it.content) }.getOrNull() },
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
        /** Токен устройства в пути: двоеточия и прочие символы FCM — в процентной записи. */
        fun pathEncoded(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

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

@Serializable
private class DocumentsListMeta(val hasMore: Boolean = false, val awaiting: Int = 0)

@Serializable
private class SupportListMeta(val hasMore: Boolean = false, val unread: Int = 0)
