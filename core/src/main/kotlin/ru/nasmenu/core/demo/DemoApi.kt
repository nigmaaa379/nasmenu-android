package ru.nasmenu.core.demo

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.Geo
import ru.nasmenu.core.domain.MoscowTime
import ru.nasmenu.core.domain.Requisites
import ru.nasmenu.core.domain.Validation
import ru.nasmenu.core.domain.issues
import ru.nasmenu.core.domain.trimmed
import ru.nasmenu.core.model.AdminDispute
import ru.nasmenu.core.model.AdminSupportList
import ru.nasmenu.core.model.AdminSupportTicket
import ru.nasmenu.core.model.PushDevice
import ru.nasmenu.core.model.SupportStatus
import ru.nasmenu.core.model.SupportTicket
import ru.nasmenu.core.model.SupportTickets
import ru.nasmenu.core.model.SupportUser
import ru.nasmenu.core.model.CardLink
import ru.nasmenu.core.model.Document
import ru.nasmenu.core.model.DocumentKind
import ru.nasmenu.core.model.DocumentLink
import ru.nasmenu.core.model.DocumentList
import ru.nasmenu.core.model.OfferAcceptance
import ru.nasmenu.core.model.FundingSource
import ru.nasmenu.core.model.MethodPurpose
import ru.nasmenu.core.model.PaymentMethod
import ru.nasmenu.core.model.Topup
import ru.nasmenu.core.model.TopupStatus
import ru.nasmenu.core.model.Wallet
import ru.nasmenu.core.model.WalletTransaction
import ru.nasmenu.core.model.AdminDisputes
import ru.nasmenu.core.model.AdminPayout
import ru.nasmenu.core.model.AdminPayoutWorker
import ru.nasmenu.core.model.AdminStats
import ru.nasmenu.core.model.AdminUser
import ru.nasmenu.core.model.BankLookup
import ru.nasmenu.core.model.Booking
import ru.nasmenu.core.model.BookingCancellation
import ru.nasmenu.core.model.BookingEscrow
import ru.nasmenu.core.model.BookingRecord
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.CheckInProof
import ru.nasmenu.core.model.Company
import ru.nasmenu.core.model.CompanyLookup
import ru.nasmenu.core.model.CompanyRequisites
import ru.nasmenu.core.model.Dispute
import ru.nasmenu.core.model.DisputeBooking
import ru.nasmenu.core.model.DisputeOpened
import ru.nasmenu.core.model.DisputeParticipant
import ru.nasmenu.core.model.DisputeParty
import ru.nasmenu.core.model.DisputeResolution
import ru.nasmenu.core.model.DisputeScope
import ru.nasmenu.core.model.DisputeShift
import ru.nasmenu.core.model.DisputeStatus
import ru.nasmenu.core.model.Earnings
import ru.nasmenu.core.model.EmployerRegistration
import ru.nasmenu.core.model.EmployerSummary
import ru.nasmenu.core.model.Funding
import ru.nasmenu.core.model.FundingState
import ru.nasmenu.core.model.Identity
import ru.nasmenu.core.model.OAuthStart
import ru.nasmenu.core.model.OtpChallenge
import ru.nasmenu.core.model.OtpChannel
import ru.nasmenu.core.model.LoginPoll
import ru.nasmenu.core.model.LoginStart
import ru.nasmenu.core.model.Me
import ru.nasmenu.core.model.Meta
import ru.nasmenu.core.model.Page
import ru.nasmenu.core.model.Payout
import ru.nasmenu.core.model.PayoutShift
import ru.nasmenu.core.model.PayoutStatus
import ru.nasmenu.core.model.PendingPayouts
import ru.nasmenu.core.model.Profile
import ru.nasmenu.core.model.ProfileUpdate
import ru.nasmenu.core.model.RatingResult
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.RosterEntry
import ru.nasmenu.core.model.RosterWorker
import ru.nasmenu.core.model.SessionToken
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.ShiftCancellation
import ru.nasmenu.core.model.ShiftDetail
import ru.nasmenu.core.model.ShiftDraft
import ru.nasmenu.core.model.ShiftStatus
import ru.nasmenu.core.model.TaxInfo
import ru.nasmenu.core.model.TaxStatus
import ru.nasmenu.core.model.WorkerRegistration
import ru.nasmenu.core.net.ApiError
import ru.nasmenu.core.net.BookingScope
import ru.nasmenu.core.net.FieldError
import ru.nasmenu.core.net.SmenaApi
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/**
 * Демо-сервер в памяти: те же правила, что у настоящего API, но без сети и Telegram.
 * Нужен для демо-режима (посмотреть приложение без аккаунта), превью и тестов.
 *
 * @param registeredAs сразу зарегистрированный пользователь (для тестов); `null` — пройти регистрацию.
 * @param latencyMs искусственная задержка, чтобы в демо были видны состояния загрузки.
 */
class DemoApi(
    private val clock: () -> Instant = Instant::now,
    registeredAs: Role? = null,
    signedIn: Boolean = false,
    private val latencyMs: Long = 0,
    /** Оферта уже принята (демо с готовым профилем); `false` — приложение попросит принять её. */
    offerAccepted: Boolean = true,
) : SmenaApi {
    companion object {
        const val USER_ID: Long = 1
        private fun error(status: Int, code: String, message: String, details: List<FieldError> = emptyList()) =
            ApiError.Server(status, code, message, details)
    }

    private val meta: Meta = DemoMeta.meta
    private val lock = Mutex()
    private var signedIn = signedIn || registeredAs != null
    private val store = DemoStore(meta, USER_ID)

    /** Кошелёк демо-пользователя: карты, номера СБП, счета на пополнение, баланс компании. */
    private val purse = DemoWallet(meta, { store.makeId() }, clock)

    /** Оферта, договоры, акты и счета — из записей и пополнений. */
    private val papers = DemoDocuments(store, purse, clock, offerAccepted)

    /** Обращения в поддержку. */
    private val help = DemoSupport(meta.support, clock)

    /** Токены устройств, которые приложение зарегистрировало в демо (для тестов). */
    val devices = mutableSetOf<String>()

    init {
        val start = clock()
        store.seedMarketplace(start)
        when (registeredAs) {
            Role.WORKER -> store.applyWorker("Анна Смирнова", "2000-04-12", "+79781234567", "Симферополь", "500100732259", start)
            Role.EMPLOYER -> store.applyEmployer(
                DemoStore.demoCompany("7707083893", "ООО «Южный склад»", "Олег Савченко"),
                "Олег Савченко", "+79787654321", "Симферополь", start,
            )
            null -> Unit
        }
        if (registeredAs == Role.EMPLOYER) purse.seedEmployer(start, me.profile?.company)
        if (registeredAs != null) help.seed(start)
    }

    /** Что «ответит ФНС» при регистрации исполнителя: `false` — не самозанятый (для демо и тестов). */
    var npdRegistered: Boolean = true

    private var me: Me
        get() = store.me
        set(value) { store.me = value }
    private val shifts get() = store.shifts
    private val bookings get() = store.bookings
    private val payouts get() = store.payouts
    private val people get() = store.people
    private val disputes get() = store.disputes
    private val escrow get() = meta.escrow

    /** Профиль с офертой и счётчиком актов на подпись — как `GET /me` сервера. */
    private fun meView(): Me = if (me.registered) {
        me.copy(offer = papers.offerStatus(), documentsAwaiting = papers.awaiting(), supportUnread = help.unread())
    } else {
        me.copy(supportUnread = help.unread())
    }

    private fun supportUser() = SupportUser(USER_ID, me.profile?.fullName ?: "Без анкеты", me.profile?.role, me.profile?.phone)

    private suspend fun <T> op(block: () -> T): T {
        if (latencyMs > 0) delay(latencyMs)
        return lock.withLock { block() }
    }

    // region Вход

    override suspend fun startLogin(): LoginStart = op {
        LoginStart(
            id = "demo", secret = "demo", expiresAt = clock().plusSeconds(600),
            deepLink = "https://t.me/${meta.botUsername}?start=login_demo",
            appLink = "tg://resolve?domain=${meta.botUsername}&start=login_demo",
        )
    }

    override suspend fun pollLogin(id: String, secret: String, code: String?): LoginPoll = op {
        signedIn = true
        LoginPoll.Approved(demoToken("telegram"))
    }

    override suspend fun startOtp(channel: OtpChannel, destination: String): OtpChallenge = op { challenge(channel, destination) }

    override suspend fun verifyOtp(id: String, code: String): SessionToken = op {
        checkCode(code)
        signedIn = true
        demoToken("email")
    }

    override suspend fun startOAuth(provider: String): OAuthStart = op { throw unavailableInDemo() }

    private fun demoToken(method: String) = SessionToken(
        "demo", expiresAt = clock().plusSeconds(30 * 86_400L), refreshToken = "demo-refresh",
        refreshExpiresAt = clock().plusSeconds(60 * 86_400L), userId = USER_ID, method = method,
    )

    private var otpChallenge: Pair<OtpChannel, String>? = null

    private fun challenge(channel: OtpChannel, destination: String): OtpChallenge {
        val issues = linkedMapOf<String, String>()
        val normalized = when (channel) {
            OtpChannel.PHONE -> Validation.phone(destination).collect(issues)
            OtpChannel.EMAIL -> Validation.email(destination).collect(issues)
        }
        throwIfInvalid(issues)
        otpChallenge = channel to normalized!!
        return OtpChallenge(
            id = "demo-otp-${channel.wire}", channel = channel.wire,
            maskedDestination = if (channel == OtpChannel.PHONE) Format.phone(normalized) else normalized,
            expiresAt = clock().plusSeconds(600), resendAfterS = 30, codeLength = 6,
        )
    }

    /** В демо подходит любой код из шести цифр. */
    private fun checkCode(code: String) {
        if (code.length != 6 || code.any { it !in '0'..'9' }) {
            throw error(400, "otp_invalid", "В демо-режиме подходит любой код из 6 цифр.")
        }
    }

    private fun unavailableInDemo() = error(503, "method_unavailable", "В демо-режиме этот способ входа недоступен.")

    override suspend fun hasSession(): Boolean = lock.withLock { signedIn }

    override suspend fun logout() {
        lock.withLock { signedIn = false }
    }

    // endregion
    // region Профиль

    override suspend fun meta(): Meta = op { meta }

    override suspend fun me(): Me = op {
        requireSession()
        meView()
    }

    override suspend fun registerWorker(registration: WorkerRegistration): Me = op {
        requireSession()
        val issues = linkedMapOf<String, String>()
        if (!registration.consent) issues["consent"] = "Нужно согласие на обработку данных."
        val name = Validation.name(registration.fullName, field = "full_name", label = "ФИО").collect(issues)
        val phone = Validation.phone(registration.phone).collect(issues)
        val inn = Validation.inn(registration.inn, personOnly = true).collect(issues)
        if (meta.city(registration.city) == null) issues["city"] = "Выберите город из списка."
        throwIfInvalid(issues)
        store.applyWorker(name!!, registration.birthDate, phone!!, registration.city, inn!!, clock(), taxFor(clock()))
        meView()
    }

    private fun taxFor(now: Instant): TaxInfo = if (npdRegistered) DemoStore.confirmedTax(now) else DemoStore.notRegisteredTax(now)

    override suspend fun registerEmployer(registration: EmployerRegistration): Me = op {
        requireSession()
        val issues = linkedMapOf<String, String>()
        if (!registration.consent) issues["consent"] = "Нужно согласие на обработку данных."
        val (requisites, companyIssues) = Requisites.check(registration.company, meta.company)
        issues.putAll(companyIssues)
        val contact = if (registration.contactName.isBlank()) requisites?.signatoryName
        else Validation.name(registration.contactName, field = "contact_name", label = "Контактное лицо").collect(issues)
        val phone = Validation.phone(registration.phone).collect(issues)
        if (meta.city(registration.city) == null) issues["city"] = "Выберите город из списка."
        throwIfInvalid(issues)
        store.applyEmployer(companyOf(requisites!!), contact!!, phone!!, registration.city, clock())
        meView()
    }

    /** В демо реквизиты «сверены с ЕГРЮЛ», если ИНН есть в справочнике. */
    private fun companyOf(requisites: CompanyRequisites, checked: Instant = clock()): Company {
        val form = meta.company.legalForms.firstOrNull { it.code == requisites.legalForm }?.title ?: ""
        val basis = meta.company.signatoryBases.firstOrNull { it.code == requisites.signatoryBasis }?.title ?: ""
        val found = DemoRegistry.company(requisites.inn)
        return Company(
            legalForm = requisites.legalForm, legalFormTitle = form, inn = requisites.inn, kpp = requisites.kpp,
            ogrn = requisites.ogrn, fullName = requisites.fullName, shortName = requisites.shortName,
            legalAddress = requisites.legalAddress, source = if (found != null) "registry" else "manual",
            registryStatus = found?.status ?: "", signatoryName = requisites.signatoryName,
            signatoryPosition = requisites.signatoryPosition, signatoryBasis = requisites.signatoryBasis,
            signatoryBasisTitle = basis, signatoryDoc = requisites.signatoryDoc, bik = requisites.bik,
            bankName = requisites.bankName, account = requisites.account, corrAccount = requisites.corrAccount,
            docEmail = requisites.docEmail, checkedAt = if (found != null) checked else null, updatedAt = checked,
        )
    }

    override suspend fun checkTaxStatus(inn: String?): Me = op {
        var profile = requireProfile()
        if (!profile.isWorker) throw error(403, "forbidden", "Проверка статуса — только для исполнителей.")
        if (inn != null) {
            if (profile.tax?.status == TaxStatus.CONFIRMED) {
                throw error(409, "inn_locked", "Статус уже подтверждён — ИНН изменить нельзя.")
            }
            val issues = linkedMapOf<String, String>()
            val clean = Validation.inn(inn, personOnly = true).collect(issues)
            throwIfInvalid(issues)
            profile = profile.copy(innMasked = "••••••" + clean!!.takeLast(4))
        }
        me = me.copy(profile = profile.copy(tax = taxFor(clock())))
        meView()
    }

    override suspend fun company(): Company = op {
        val profile = requireProfile()
        if (!profile.isEmployer) throw error(403, "forbidden", "Реквизиты есть только у компаний.")
        profile.company ?: throw error(404, "not_found", "Реквизиты ещё не заполнены.")
    }

    override suspend fun updateCompany(requisites: CompanyRequisites): Me = op {
        val profile = requireProfile()
        if (!profile.isEmployer) throw error(403, "forbidden", "Реквизиты есть только у компаний.")
        val (clean, found) = Requisites.check(requisites, meta.company)
        val issues = found.toMutableMap()
        val saved = profile.company
        if (saved != null && clean != null && clean.inn != saved.inn) {
            issues["company.inn"] = "ИНН компании изменить нельзя — напишите в поддержку."
        }
        throwIfInvalid(issues)
        val company = companyOf(clean!!)
        me = me.copy(profile = profile.copy(company = company, companyName = company.shortName.ifEmpty { company.fullName }))
        meView()
    }

    override suspend fun lookupCompany(inn: String): CompanyLookup = op {
        requireSession()
        val digits = inn.filter { it.isDigit() }
        val issues = linkedMapOf<String, String>()
        Validation.companyInn(digits, individual = digits.length == 12).collect(issues)
        if (issues.isNotEmpty()) throw error(422, "validation_failed", "Проверьте ИНН.", listOf(FieldError("inn", issues.values.first())))
        DemoRegistry.company(digits) ?: throw error(404, "not_found", "Организация с таким ИНН не найдена — заполните реквизиты вручную.")
    }

    override suspend fun lookupBank(bik: String): BankLookup = op {
        requireSession()
        val issues = linkedMapOf<String, String>()
        val clean = Validation.bik(bik).collect(issues)
        if (clean == null) throw error(422, "validation_failed", "Проверьте БИК.", listOf(FieldError("bik", issues.values.first())))
        if (clean == DemoStore.DEMO_BIK) BankLookup(clean, "ПАО Сбербанк", "30101810400000000225")
        else BankLookup(clean, "ТЕСТОВЫЙ БАНК", Validation.withAccountKey(clean, "30101810" + "0" + "00000000" + clean.takeLast(3), corr = true))
    }

    override suspend fun updateProfile(update: ProfileUpdate): Me = op {
        var profile = requireProfile()
        val issues = linkedMapOf<String, String>()
        update.city?.let { city ->
            val region = meta.regionOfCity(city)
            if (region != null) profile = profile.copy(city = city, region = region.name)
            else issues["city"] = "Выберите город из списка."
        }
        update.notifyNew?.let { profile = profile.copy(notifyNew = it) }
        update.payoutBank?.let { bank ->
            if (bank.isEmpty()) profile = profile.copy(payoutBank = null)
            else Validation.bankName(bank).collect(issues)?.let { profile = profile.copy(payoutBank = it) }
        }
        throwIfInvalid(issues)
        me = me.copy(profile = profile)
        if (!profile.payoutBank.isNullOrEmpty()) {
            payouts.values.filter { it.workerId == USER_ID }.forEach { executePayout(it.payout.id) }
        }
        meView()
    }

    override suspend fun linkTelegram(): LoginStart = op { throw unavailableInDemo() }

    override suspend fun linkOAuth(provider: String): OAuthStart = op { throw unavailableInDemo() }

    override suspend fun linkOtp(channel: OtpChannel, destination: String): OtpChallenge = op {
        requireSession()
        challenge(channel, destination)
    }

    override suspend fun confirmLinkOtp(id: String, code: String): Identity = op {
        requireSession()
        checkCode(code)
        val (channel, destination) = otpChallenge ?: throw error(404, "not_found", "Код не найден. Запросите новый.")
        otpChallenge = null
        if (me.identities.any { it.provider == channel.wire && it.display == destination }) {
            throw error(409, "identity_exists", "Этот способ уже привязан к аккаунту.")
        }
        val identity = Identity(
            id = (me.identities.maxOfOrNull { it.id } ?: 0) + 1, provider = channel.wire,
            title = if (channel == OtpChannel.PHONE) "Телефон" else "Почта",
            display = if (channel == OtpChannel.PHONE) Format.phone(destination) else destination, createdAt = clock(),
        )
        me = me.copy(identities = me.identities + identity)
        identity
    }

    override suspend fun unlinkIdentity(id: Long) = op {
        requireSession()
        val identity = me.identities.firstOrNull { it.id == id } ?: throw error(404, "not_found", "Способ входа не найден.")
        if (me.identities.size <= 1) throw error(409, "last_identity", "Это единственный способ входа — сначала добавьте другой.")
        if (!identity.removable) throw error(409, "identity_locked", "Этот способ входа отвязать нельзя.")
        me = me.copy(identities = me.identities - identity)
    }

    override suspend fun deleteAccount() = op {
        requireSession()
        bookings.entries.removeAll { it.value.workerId == USER_ID }
        shifts.entries.removeAll { it.value.ownerId == USER_ID }
        me = DemoStore.freshMe(USER_ID, clock())
        help.forget()
        devices.clear()
        signedIn = false
    }

    // endregion
    // region Смены

    override suspend fun shifts(city: String?, category: String?, limit: Int, offset: Int): Page<Shift> = op {
        val profile = requireProfile()
        val target = city ?: profile.city
        val now = clock()
        val minBook = meta.rules.minBookBeforeMin * 60L
        val open = shifts.values
            .filter { it.shift.city == target && it.shift.status == ShiftStatus.OPEN && it.ownerId != USER_ID }
            .filter { Duration.between(now, it.shift.startsAt).seconds >= minBook }
            .filter { !fundingRequired || it.shift.funded }
            .filter { category == null || it.shift.category == category }
            .map { store.withCounts(it.shift) }
            .sortedWith(compareBy<Shift> { it.startsAt }.thenBy { it.id })
        Page(open.drop(offset).take(limit), hasMore = open.size > offset + limit, offset = offset)
    }

    override suspend fun shift(id: Int): ShiftDetail = op {
        requireProfile()
        val stored = requireShift(id)
        val shift = if (stored.ownerId == USER_ID) ownerView(stored) else store.withCounts(stored.shift).copy(checkinCode = null)
        val mine = bookings.values
            .filter { it.record.shiftId == id && it.workerId == USER_ID }
            .maxByOrNull { it.record.createdAt }
            ?.let { recordWithRating(it, forEmployer = false) }
        ShiftDetail(shift, mine)
    }

    override suspend fun createShift(draft: ShiftDraft): Shift = op {
        val profile = requireProfile()
        if (!profile.isEmployer) throw error(403, "forbidden", "Создавать смены могут только работодатели.")
        papers.requireOffer()
        val clean = draft.trimmed()
        val issues = clean.issues(meta, clock())
        issues.values.sorted().firstOrNull()?.let { throw error(422, "rule_violation", it) }
        val category = meta.category(clean.category)
        val region = meta.regionOfCity(clean.city)
        if (category == null || region == null) throw error(422, "rule_violation", "Выберите категорию и город.")
        val id = store.makeId()
        val shift = Shift(
            id = id, title = clean.title, category = category.code, categoryTitle = category.title,
            region = region.name, city = clean.city, address = clean.address, lat = clean.lat, lon = clean.lon,
            startsAt = clean.startsAt, endsAt = clean.endsAt, pay = clean.pay, slots = clean.slots,
            description = clean.description,
            employer = EmployerSummary(profile.displayName, profile.rating, profile.ratingCount),
            checkinCode = "%04d".format(1000 + id % 9000),
            funded = !escrow.enabled,
        )
        shifts[id] = DemoShift(shift, USER_ID)
        ownerView(shifts.getValue(id))
    }

    override suspend fun cancelShift(id: Int): ShiftCancellation = op {
        val stored = requireOwnShift(id)
        if (stored.shift.status != ShiftStatus.OPEN) throw error(409, "conflict", "Смена уже отменена или закрыта.")
        if (clock() >= stored.shift.startsAt) throw error(409, "conflict", "Смена уже началась — отменить её нельзя.")
        val updated = stored.copy(shift = stored.shift.copy(status = ShiftStatus.CANCELLED))
        shifts[id] = updated
        var notified = 0
        for ((key, booking) in bookings.entries.toList()) {
            if (booking.record.shiftId == id && booking.record.status.isActive) {
                bookings[key] = booking.copy(record = booking.record.copy(status = BookingStatus.SHIFT_CANCELLED))
                notified++
            }
        }
        ShiftCancellation(ownerView(updated), notified)
    }

    override suspend fun myShifts(includePast: Boolean): List<Shift> = op {
        if (!requireProfile().isEmployer) throw error(403, "forbidden", "Раздел для работодателей.")
        val now = clock()
        val mine = shifts.values
            .filter { it.ownerId == USER_ID && (includePast || it.shift.endsAt > now) }
            .map(::ownerView)
        if (includePast) mine.sortedByDescending { it.startsAt } else mine.sortedBy { it.startsAt }
    }

    override suspend fun roster(shiftId: Int): List<RosterEntry> = op {
        requireOwnShift(shiftId)
        bookings.values
            .filter { it.record.shiftId == shiftId }
            .sortedBy { it.record.createdAt }
            .map { stored ->
                val person = people[stored.workerId]
                RosterEntry(
                    id = stored.record.id, status = stored.record.status, createdAt = stored.record.createdAt,
                    checkinAt = stored.record.checkinAt, checkoutAt = stored.record.checkoutAt, rated = stored.ratedByEmployer,
                    escrow = escrowOf(stored), dispute = disputeFor(stored.record.id),
                    canDispute = canDispute(stored, DisputeParty.EMPLOYER),
                    worker = RosterWorker(
                        name = person?.profile?.fullName ?: "Исполнитель",
                        phone = person?.profile?.phone ?: "+79780000000",
                        rating = person?.profile?.rating, ratingCount = person?.profile?.ratingCount ?: 0,
                        strikes = person?.profile?.strikes ?: 0,
                    ),
                )
            }
    }

    // endregion
    // region Записи

    override suspend fun book(shiftId: Int): Booking = op {
        val profile = requireProfile()
        if (!profile.isWorker) throw error(403, "forbidden", "Записываться на смены могут только исполнители.")
        if (profile.blocked) throw error(403, "forbidden", "Аккаунт заблокирован за отмены или невыходы. Напишите в поддержку.")
        if (!profile.canBook) throw error(403, "tax_status_required", profile.tax?.message ?: "Брать смены могут только самозанятые или ИП.")
        papers.requireOffer()
        val shift = store.withCounts(requireShift(shiftId).shift)
        val now = clock()
        if (shift.status != ShiftStatus.OPEN) throw error(409, "conflict", "Смена отменена работодателем.")
        if (fundingRequired && !shift.funded) {
            throw error(409, "conflict", "Работодатель ещё не оплатил смену — запись откроется после оплаты.")
        }
        if (Duration.between(now, shift.startsAt).seconds < meta.rules.minBookBeforeMin * 60L) {
            throw error(409, "conflict", "Запись на эту смену уже закрыта.")
        }
        val mine = bookings.values.filter { it.workerId == USER_ID }
        if (mine.any { it.record.shiftId == shiftId && (it.record.status.isActive || it.record.status == BookingStatus.COMPLETED) }) {
            throw error(409, "conflict", "Вы уже записаны на эту смену.")
        }
        val overlap = mine.firstOrNull { b ->
            val other = shifts[b.record.shiftId]?.shift
            b.record.status.isActive && other != null && other.startsAt < shift.endsAt && shift.startsAt < other.endsAt
        }
        overlap?.let { o -> shifts[o.record.shiftId]?.shift?.title }?.let { title ->
            throw error(409, "conflict", "Пересекается с другой вашей сменой: «$title».")
        }
        if (shift.freeSlots <= 0) throw error(409, "conflict", "Свободных мест не осталось.")
        val record = store.makeRecord(shift, BookingStatus.BOOKED, now)
        bookings[record.id] = DemoBooking(record, USER_ID)
        view(record.id)
    }

    override suspend fun myBookings(scope: BookingScope, limit: Int): List<Booking> = op {
        if (!requireProfile().isWorker) throw error(403, "forbidden", "Раздел для исполнителей.")
        val mine = bookings.values.filter { it.workerId == USER_ID }
        val picked = if (scope == BookingScope.ACTIVE) mine.filter { it.record.status.isActive } else mine
        val key = { b: DemoBooking -> shifts[b.record.shiftId]?.shift?.startsAt ?: Instant.MIN }
        val sorted = if (scope == BookingScope.ACTIVE) picked.sortedBy(key) else picked.sortedByDescending(key)
        sorted.take(limit).map { view(it.record.id) }
    }

    override suspend fun cancelBooking(id: Int): BookingCancellation = op {
        val stored = requireOwnBooking(id)
        if (stored.record.status != BookingStatus.BOOKED) throw error(409, "conflict", "Эту запись уже нельзя отменить.")
        val shift = requireShift(stored.record.shiftId).shift
        val now = clock()
        if (now >= shift.startsAt) throw error(409, "conflict", "Смена уже началась — отменить запись нельзя.")
        val late = now >= stored.record.freeCancelUntil
        bookings[id] = stored.copy(record = stored.record.copy(
            status = if (late) BookingStatus.LATE_CANCEL else BookingStatus.CANCELLED, cancelledAt = now,
        ))
        var profile = requireProfile()
        if (late) {
            val strikes = profile.strikes + 1
            profile = profile.copy(strikes = strikes, blocked = strikes >= meta.rules.maxStrikes)
            me = me.copy(profile = profile)
        }
        BookingCancellation(view(id), late, profile.strikes, meta.rules.maxStrikes, profile.blocked)
    }

    override suspend fun checkIn(bookingId: Int, proof: CheckInProof): Booking = op {
        val stored = requireOwnBooking(bookingId)
        if (stored.record.status == BookingStatus.CHECKED_IN) throw error(409, "conflict", "Вы уже отметились на этой смене.")
        if (stored.record.status != BookingStatus.BOOKED) throw error(409, "conflict", "По этой записи отметка недоступна.")
        val shift = requireShift(stored.record.shiftId).shift
        val now = clock()
        if (now < stored.record.checkinOpensAt) {
            throw error(422, "rule_violation",
                "Отметиться можно с ${Format.time(stored.record.checkinOpensAt)} (${meta.rules.checkinBeforeMin} мин до начала).")
        }
        if (now > stored.record.checkinClosesAt) {
            throw error(422, "rule_violation", "Время для отметки прихода истекло. Свяжитесь с работодателем.")
        }
        when (proof) {
            is CheckInProof.Location -> {
                val distance = Geo.distanceMeters(proof.lat, proof.lon, shift.lat, shift.lon)
                if (distance > meta.rules.checkinRadiusM) {
                    throw error(422, "rule_violation",
                        "Вы в ${distance.toInt()} м от объекта, нужно не дальше ${meta.rules.checkinRadiusM} м. " +
                            "Подойдите ближе или введите код у работодателя.")
                }
            }
            is CheckInProof.Code -> if (proof.code.trim() != shift.checkinCode) {
                throw error(422, "rule_violation", "Неверный код. Уточните его у работодателя на объекте.")
            }
        }
        bookings[bookingId] = stored.copy(record = stored.record.copy(status = BookingStatus.CHECKED_IN, checkinAt = now))
        view(bookingId)
    }

    override suspend fun checkOut(bookingId: Int): Booking = op {
        val stored = requireOwnBooking(bookingId)
        if (stored.record.status != BookingStatus.CHECKED_IN) throw error(409, "conflict", "Сначала отметьте приход на смену.")
        bookings[bookingId] = stored.copy(record = stored.record.copy(status = BookingStatus.CHECKED_OUT, checkoutAt = clock()))
        view(bookingId)
    }

    override suspend fun confirm(bookingId: Int): BookingRecord = op {
        var stored = requireEmployerBooking(bookingId)
        if (stored.record.status != BookingStatus.CHECKED_IN && stored.record.status != BookingStatus.CHECKED_OUT) {
            throw error(409, "conflict", "Подтвердить можно только смену, на которую исполнитель отметился.")
        }
        if (disputeFor(bookingId)?.status == DisputeStatus.OPEN) {
            throw error(409, "conflict", "По смене открыт спор — решение примет поддержка НаСмену.")
        }
        stored = stored.copy(record = stored.record.copy(status = BookingStatus.COMPLETED))
        bookings[bookingId] = stored
        val shift = requireShift(stored.record.shiftId).shift
        addPayout(stored, shift.pay)
        recordWithRating(stored, forEmployer = true)
    }

    override suspend fun markNoShow(bookingId: Int): BookingRecord = op {
        var stored = requireEmployerBooking(bookingId)
        if (stored.record.status != BookingStatus.BOOKED) {
            throw error(409, "conflict", "Исполнитель уже отметился или запись неактивна.")
        }
        if (clock() <= stored.record.checkinClosesAt) {
            throw error(422, "rule_violation", "Отметить невыход можно после закрытия окна отметки прихода.")
        }
        stored = stored.copy(record = stored.record.copy(status = BookingStatus.NO_SHOW))
        bookings[bookingId] = stored
        people[stored.workerId]?.let { p -> people[p.id] = p.copy(profile = p.profile.copy(strikes = p.profile.strikes + 1)) }
        recordWithRating(stored, forEmployer = true)
    }

    override suspend fun rate(bookingId: Int, score: Int): RatingResult = op {
        if (score !in 1..5) throw error(422, "rule_violation", "Оценка — от 1 до 5.")
        val stored = bookings[bookingId]
        val owner = stored?.let { shifts[it.record.shiftId]?.ownerId }
        if (stored == null || owner == null) throw error(404, "not_found", "Запись не найдена.")
        val byWorker = stored.workerId == USER_ID
        if (!byWorker && owner != USER_ID) throw error(404, "not_found", "Запись не найдена.")
        if (stored.record.status != BookingStatus.COMPLETED) throw error(409, "conflict", "Оценить можно только подтверждённую смену.")
        if (clock() > stored.record.rateUntil) throw error(422, "rule_violation", "Срок для оценки этой смены истёк.")
        if (if (byWorker) stored.ratedByWorker else stored.ratedByEmployer) throw error(409, "conflict", "Вы уже оценили эту смену.")
        bookings[bookingId] = if (byWorker) stored.copy(ratedByWorker = true) else stored.copy(ratedByEmployer = true)
        RatingResult(bookingId, score)
    }

    override suspend fun earnings(): Earnings = op {
        val profile = requireProfile()
        if (!profile.isWorker) throw error(403, "forbidden", "Раздел для исполнителей.")
        val mine = payouts.values.filter { it.workerId == USER_ID }.map { it.payout }
        val monthStart = MoscowTime.zoned(clock()).withDayOfMonth(1).truncatedTo(ChronoUnit.DAYS).toInstant()
        val completed = bookings.values.count { it.workerId == USER_ID && it.record.status == BookingStatus.COMPLETED }
        Earnings(
            pending = mine.filter { it.status == PayoutStatus.PENDING }.sumOf { it.amount },
            paid = mine.filter { it.status == PayoutStatus.PAID }.sumOf { it.amount },
            month = mine.filter { it.createdAt >= monthStart }.sumOf { it.amount },
            completed = completed, payoutBank = profile.payoutBank, payoutPhone = profile.phone,
            recent = mine.sortedByDescending { it.createdAt }.take(10),
            guaranteed = guaranteedForMe(),
        )
    }

    // endregion
    // region Безопасная сделка

    override suspend fun funding(shiftId: Int): FundingState = op {
        val stored = requireOwnShift(shiftId)
        FundingState(fundingOf(stored) ?: Funding(), ownerView(stored))
    }

    override suspend fun startFunding(shiftId: Int, source: FundingSource, methodId: Int?): FundingState = op {
        var stored = requireOwnShift(shiftId)
        if (!escrow.enabled) throw error(409, "conflict", "Оплата смен через приложение не подключена.")
        if (stored.shift.funded) throw error(409, "conflict", "Смена уже оплачена.")
        if (stored.shift.status != ShiftStatus.OPEN) throw error(409, "conflict", "Смена отменена или закрыта — оплата не нужна.")
        if (clock() >= stored.shift.startsAt) throw error(409, "conflict", "Смена уже началась — оплатить её нельзя.")
        val total = fundingOf(stored)?.total ?: 0
        when (source) {
            FundingSource.CARD -> purse.requirePaymentCard(methodId)
            FundingSource.BALANCE -> purse.debit(shiftId, stored.shift.title, total)
            FundingSource.CHECKOUT -> Unit
        }
        // В демо оплата проходит сразу — без страницы платёжного партнёра.
        stored = stored.copy(shift = stored.shift.copy(funded = true), paidAt = clock(), source = source,
            methodTitle = when (source) {
                FundingSource.CARD -> purse.methods[methodId]?.title
                FundingSource.BALANCE -> DemoWallet.BALANCE_TITLE
                FundingSource.CHECKOUT -> "Карта"
            })
        shifts[shiftId] = stored
        FundingState(fundingOf(stored) ?: Funding(), ownerView(stored))
    }

    override suspend fun openDispute(bookingId: Int, reason: String, comment: String): DisputeOpened = op {
        val profile = requireProfile()
        val stored = bookings[bookingId]
        val owner = stored?.let { shifts[it.record.shiftId]?.ownerId }
        if (stored == null || owner == null) throw error(404, "not_found", "Запись не найдена.")
        val party = when {
            profile.isWorker && stored.workerId == USER_ID -> DisputeParty.WORKER
            profile.isEmployer && owner == USER_ID -> DisputeParty.EMPLOYER
            else -> throw error(404, "not_found", "Запись не найдена.")
        }
        if (!escrow.enabled) throw error(409, "conflict", "Споры доступны только для смен с безопасной сделкой.")
        val reasons = if (party == DisputeParty.WORKER) meta.disputeReasons.worker else meta.disputeReasons.employer
        val picked = reasons.firstOrNull { it.code == reason }
            ?: throw error(422, "rule_violation", "Выберите причину спора из списка.")
        val text = comment.trim()
        if (text.length !in escrow.commentMin..escrow.commentMax) {
            throw error(422, "rule_violation", "Опишите ситуацию: от ${escrow.commentMin} до ${escrow.commentMax} символов.")
        }
        disputeProblem(stored, party)?.let { (status, message) ->
            throw error(status, if (status == 409) "conflict" else "rule_violation", message)
        }
        val id = store.makeId()
        val dispute = Dispute(
            id = id, bookingId = bookingId, openedBy = party, reason = picked.code, reasonTitle = picked.title,
            comment = text, createdAt = clock(),
        )
        disputes[id] = dispute
        DisputeOpened(dispute, escrowOf(stored), canDispute = false, bookingId = bookingId, bookingStatus = stored.record.status)
    }

    // endregion
    // region Кошелёк

    override suspend fun wallet(): Wallet = op {
        val profile = requireProfile()
        if (profile.isWorker) workerWallet() else employerWallet()
    }

    override suspend fun walletTransactions(offset: Int, limit: Int): Page<WalletTransaction> = op {
        val profile = requireProfile()
        val all = if (profile.isWorker) workerTransactions() else employerTransactions()
        Page(all.drop(offset).take(limit), all.size > offset + limit, offset)
    }

    override suspend fun sbpBanks(): List<String> = op {
        requireProfile()
        DemoStore.SBP_BANKS
    }

    override suspend fun addSbpPayout(phone: String, bank: String): PaymentMethod = op {
        val profile = requireProfile()
        if (!profile.isWorker) throw error(403, "forbidden", "Раздел для исполнителей.")
        purse.addSbp(phone, bank).also { retryPayouts() }
    }

    override suspend fun startPayoutCard(): CardLink = op {
        val profile = requireProfile()
        if (!profile.isWorker) throw error(403, "forbidden", "Раздел для исполнителей.")
        purse.addPayoutCard().also { retryPayouts() }
    }

    override suspend fun startCardBinding(): PaymentMethod = op {
        val profile = requireProfile()
        if (!profile.isEmployer) throw error(403, "forbidden", "Карты для оплаты смен есть только у компаний.")
        purse.bindCard()
    }

    override suspend fun setDefaultMethod(id: Int): PaymentMethod = op {
        requireProfile()
        purse.setDefault(id)
    }

    override suspend fun removeMethod(id: Int) = op {
        requireProfile()
        purse.remove(id)
    }

    override suspend fun createTopup(amount: Int): Topup = op {
        val profile = requireProfile()
        if (!profile.isEmployer) throw error(403, "forbidden", "Пополнение доступно только компаниям.")
        papers.requireOffer()
        purse.createTopup(amount, profile.company)
    }

    override suspend fun cancelTopup(id: Int): Topup = op {
        requireProfile()
        purse.cancelTopup(id)
    }

    private fun workerWallet(): Wallet = store.workerWallet(purse, guaranteedForMe(), clock())
    private fun workerTransactions(): List<WalletTransaction> = store.workerTransactions(purse)
    private fun employerWallet(): Wallet = store.employerWallet(purse, escrow, clock())
    private fun employerTransactions(): List<WalletTransaction> = store.employerTransactions(purse, escrow, clock())

    /** После добавления способа выплаты — повторить зависшие выплаты. */
    private fun retryPayouts() {
        payouts.keys.toList().forEach(::executePayout)
    }

    // endregion
    // region Документы

    override suspend fun documents(kind: DocumentKind?, offset: Int, limit: Int): DocumentList = op {
        requireProfile()
        val all = papers.all().filter { kind == null || it.kind == kind }
        DocumentList(all.drop(offset).take(limit), all.size > offset + limit, papers.awaiting())
    }

    override suspend fun document(id: Int): Document = op {
        requireProfile()
        papers.find(id)
    }

    override suspend fun signDocument(id: Int): Document = op {
        requireProfile()
        papers.sign(id)
    }

    override suspend fun documentLink(id: Int): DocumentLink = op {
        requireProfile()
        papers.find(id)
        throw error(503, "method_unavailable", "В демо-режиме PDF не формируется — в рабочем приложении документ откроется в браузере.")
    }

    override suspend fun acceptOffer(version: String): OfferAcceptance = op {
        requireProfile()
        val doc = papers.accept(version)
        OfferAcceptance(papers.offerStatus(), doc)
    }

    // endregion
    // region Администратор: счета

    override suspend fun adminTopups(status: TopupStatus): List<Topup> = op {
        requireAdmin()
        purse.topups.values.filter { it.status == status }.sortedBy { it.createdAt }
    }

    override suspend fun confirmTopup(id: Int, bankRef: String): Topup = op {
        requireAdmin()
        purse.confirmTopup(id)
    }

    // endregion
    // region Уведомления и поддержка

    override suspend fun registerDevice(token: String, environment: String, appVersion: String): PushDevice = op {
        requireSession()
        if (token.isBlank()) throw error(422, "validation_failed", "Пустой токен устройства.", listOf(FieldError("token", "Пустой токен устройства.")))
        devices += token
        PushDevice("android", environment, pushEnabled = meta.push.android)
    }

    override suspend fun unregisterDevice(token: String) = op {
        requireSession()
        devices -= token
        Unit
    }

    override suspend fun supportTickets(offset: Int, limit: Int): SupportTickets = op {
        requireSession()
        help.list(offset, limit)
    }

    override suspend fun supportTicket(id: Int): SupportTicket = op {
        requireSession()
        help.get(id)
    }

    override suspend fun createSupportTicket(topic: String, message: String, subject: String, bookingId: Int?): SupportTicket = op {
        requireSession()
        help.create(topic, message, subject, bookingId)
    }

    override suspend fun replySupport(id: Int, message: String): SupportTicket = op {
        requireSession()
        help.reply(id, message)
    }

    override suspend fun closeSupportTicket(id: Int): SupportTicket = op {
        requireSession()
        help.close(id)
    }

    override suspend fun adminSupport(status: SupportStatus?): AdminSupportList = op {
        requireAdmin()
        help.adminList(status, supportUser())
    }

    override suspend fun adminSupportTicket(id: Int): AdminSupportTicket = op {
        requireAdmin()
        help.adminGet(id, supportUser())
    }

    override suspend fun adminReplySupport(id: Int, message: String): AdminSupportTicket = op {
        requireAdmin()
        help.adminReply(id, message, supportUser())
    }

    override suspend fun adminCloseSupport(id: Int): AdminSupportTicket = op {
        requireAdmin()
        help.adminClose(id, supportUser())
    }

    // endregion
    // region Споры (администратор)

    override suspend fun adminDisputes(scope: DisputeScope): AdminDisputes = op {
        requireAdmin()
        val all = disputes.values.toList()
        val items = when (scope) {
            DisputeScope.ALL -> all.sortedByDescending { it.id }
            DisputeScope.OPEN -> all.filter { it.status == DisputeStatus.OPEN }.sortedWith(compareBy({ it.createdAt }, { it.id }))
            DisputeScope.RESOLVED -> all.filter { it.status == DisputeStatus.RESOLVED }.sortedWith(compareBy({ it.createdAt }, { it.id }))
        }
        AdminDisputes(items.mapNotNull(::adminDispute), all.count { it.status == DisputeStatus.OPEN })
    }

    override suspend fun resolveDispute(id: Int, workerAmount: Int, comment: String): AdminDispute = op {
        requireAdmin()
        val dispute = disputes[id] ?: throw error(404, "not_found", "Спор не найден.")
        val stored = bookings[dispute.bookingId] ?: throw error(404, "not_found", "Спор не найден.")
        val shift = requireShift(stored.record.shiftId).shift
        if (dispute.status != DisputeStatus.OPEN) throw error(409, "conflict", "Спор уже решён.")
        if (workerAmount !in 0..shift.pay) throw error(422, "rule_violation", "Сумма исполнителю — от 0 до ${shift.pay} ₽.")
        val resolution = when (workerAmount) {
            shift.pay -> DisputeResolution.WORKER
            0 -> DisputeResolution.EMPLOYER
            else -> DisputeResolution.SPLIT
        }
        disputes[id] = dispute.copy(
            status = DisputeStatus.RESOLVED, resolution = resolution, workerAmount = workerAmount,
            resolutionComment = comment.trim().take(escrow.commentMax), resolvedAt = clock(),
        )
        val wasNoShow = stored.record.status == BookingStatus.NO_SHOW
        val completed = stored.copy(record = stored.record.copy(status = BookingStatus.COMPLETED))
        bookings[completed.record.id] = completed
        if (wasNoShow && workerAmount > 0) {
            // Невыход оказался ошибочным — снимаем штраф.
            allPeople().firstOrNull { it.id == stored.workerId }?.let { p ->
                save(p.copy(profile = p.profile.copy(strikes = maxOf(0, p.profile.strikes - 1))))
            }
        }
        if (workerAmount > 0) addPayout(completed, workerAmount)
        adminDispute(disputes.getValue(id)) ?: throw error(404, "not_found", "Спор не найден.")
    }

    // endregion
    // region Администратор

    override suspend fun adminStats(): AdminStats = op {
        requireAdmin()
        val everyone = allPeople()
        val workers = everyone.filter { it.profile.isWorker }
        val employers = everyone.filter { it.profile.isEmployer }
        val now = clock()
        val monthAgo = now.minusSeconds(30 * 86_400L)
        val recent = bookings.values.filter { it.record.createdAt > monthAgo }
        val byStatus = recent.groupingBy { it.record.status.name.lowercase() }.eachCount()
        val finished = recent.filter { it.record.status == BookingStatus.COMPLETED || it.record.status == BookingStatus.NO_SHOW }
        val fill = if (finished.isEmpty()) null
        else finished.count { it.record.status == BookingStatus.COMPLETED }.toDouble() / finished.size * 100
        val paid = payouts.values.filter { it.payout.status == PayoutStatus.PAID && (it.payout.paidAt ?: Instant.MIN) > monthAgo }
        AdminStats(
            workers = workers.size, employers = employers.size,
            employersPending = employers.count { !it.profile.verified },
            blocked = everyone.count { it.profile.blocked },
            openShifts = shifts.values.count { it.shift.status == ShiftStatus.OPEN && it.shift.startsAt > now },
            bookings30d = byStatus, fillRate = fill?.let { (it * 10).roundToInt() / 10.0 },
            payoutsPending = payouts.values.filter { it.payout.status == PayoutStatus.PENDING }.sumOf { it.payout.amount },
            payoutsPaid30d = paid.sumOf { it.payout.amount },
            workersByRegion = workers.groupingBy { it.profile.region }.eachCount(),
            disputesOpen = disputes.values.count { it.status == DisputeStatus.OPEN },
        )
    }

    override suspend fun pendingEmployers(): List<AdminUser> = op {
        requireAdmin()
        allPeople().filter { it.profile.isEmployer && !it.profile.verified && !it.profile.blocked }
            .sortedBy { it.id }.map(::adminUser)
    }

    override suspend fun verifyEmployer(id: Long): AdminUser = op {
        requireAdmin()
        val pending = requirePendingEmployer(id)
        if (pending.profile.company == null) throw error(409, "conflict", "Компания ещё не заполнила реквизиты — подтвердить нельзя.")
        val person = pending.copy(profile = pending.profile.copy(verified = true))
        save(person)
        adminUser(person)
    }

    override suspend fun rejectEmployer(id: Long): AdminUser = op {
        requireAdmin()
        val person = requirePendingEmployer(id).let { it.copy(profile = it.profile.copy(blocked = true)) }
        save(person)
        adminUser(person)
    }

    override suspend fun setBlocked(userId: Long, blocked: Boolean): AdminUser = op {
        requireAdmin()
        val found = allPeople().firstOrNull { it.id == userId } ?: throw error(404, "not_found", "Пользователь не найден.")
        val profile = found.profile.copy(blocked = blocked).let { if (!blocked) it.copy(strikes = 0) else it }
        val person = found.copy(profile = profile)
        save(person)
        adminUser(person)
    }

    override suspend fun pendingPayouts(): PendingPayouts = op {
        requireAdmin()
        val items = payouts.values.filter { it.payout.status == PayoutStatus.PENDING }
            .sortedBy { it.payout.createdAt }.map(::adminPayout)
        PendingPayouts(items, items.size, items.sumOf { it.amount })
    }

    override suspend fun markPayoutPaid(id: Int): AdminPayout = op {
        requireAdmin()
        val entry = payouts[id] ?: throw error(404, "not_found", "Выплата не найдена.")
        if (entry.payout.status != PayoutStatus.PENDING) throw error(409, "conflict", "Выплата уже отмечена.")
        val updated = entry.copy(payout = entry.payout.copy(status = PayoutStatus.PAID, paidAt = clock(), error = null))
        payouts[id] = updated
        adminPayout(updated)
    }

    // endregion
    // region Вспомогательное

    private fun requireSession() {
        if (!signedIn) throw error(401, "unauthorized", "Войдите заново.")
    }

    private fun requireProfile(): Profile {
        requireSession()
        val profile = me.profile
        if (profile == null || !me.registered) throw error(403, "registration_required", "Сначала завершите регистрацию.")
        return profile
    }

    private fun requireAdmin() {
        requireSession()
        if (!me.isAdmin) throw error(403, "forbidden", "Доступно только администратору.")
    }

    private fun throwIfInvalid(issues: Map<String, String>) {
        if (issues.isEmpty()) return
        val details = issues.toSortedMap().map { (k, v) -> FieldError(k, v) }
        throw error(422, "validation_failed", "Проверьте поля формы.", details)
    }

    private fun requireShift(id: Int): DemoShift = shifts[id] ?: throw error(404, "not_found", "Смена не найдена.")

    private fun requireOwnShift(id: Int): DemoShift {
        requireProfile()
        val stored = requireShift(id)
        if (stored.ownerId != USER_ID) throw error(404, "not_found", "Смена не найдена.")
        return stored
    }

    private fun requireOwnBooking(id: Int): DemoBooking {
        requireProfile()
        val stored = bookings[id]
        if (stored == null || stored.workerId != USER_ID) throw error(404, "not_found", "Запись не найдена.")
        return stored
    }

    private fun requireEmployerBooking(id: Int): DemoBooking {
        requireProfile()
        val stored = bookings[id]
        if (stored == null || shifts[stored.record.shiftId]?.ownerId != USER_ID) throw error(404, "not_found", "Запись не найдена.")
        return stored
    }

    private fun recordWithRating(stored: DemoBooking, forEmployer: Boolean): BookingRecord = stored.record.copy(
        rated = if (forEmployer) stored.ratedByEmployer else stored.ratedByWorker,
        escrow = escrowOf(stored), dispute = disputeFor(stored.record.id),
        canDispute = canDispute(stored, if (forEmployer) DisputeParty.EMPLOYER else DisputeParty.WORKER),
    )

    /** Запись исполнителя в формате API: телефон работодателя — только пока запись активна. */
    private fun view(id: Int): Booking {
        val stored = bookings[id]
        val owned = stored?.let { shifts[it.record.shiftId] }
        if (stored == null || owned == null) throw error(404, "not_found", "Запись не найдена.")
        val shift = store.withCounts(owned.shift).copy(checkinCode = null)
        val phone = if (stored.record.status.isActive) people[owned.ownerId]?.profile?.phone ?: "+79785550050" else null
        return Booking(recordWithRating(stored, forEmployer = false), shift, phone)
    }

    private val fundingRequired: Boolean get() = escrow.enabled && escrow.required

    /** Смена для владельца: счётчики мест и статус оплаты. */
    private fun ownerView(stored: DemoShift): Shift = store.withCounts(stored.shift).copy(funding = fundingOf(stored))

    private fun fundingOf(stored: DemoShift): Funding? = store.fundingOf(stored, escrow, clock())
    private fun disputeFor(bookingId: Int): Dispute? = store.disputeFor(bookingId)
    private fun payoutFor(bookingId: Int): Payout? = store.payoutFor(bookingId)
    private fun escrowOf(stored: DemoBooking): BookingEscrow? = store.escrowOf(stored, escrow)
    private fun disputeProblem(stored: DemoBooking, party: DisputeParty): Pair<Int, String>? =
        store.disputeProblem(stored, party, escrow, clock())

    private fun canDispute(stored: DemoBooking, party: DisputeParty): Boolean =
        escrow.enabled && disputeProblem(stored, party) == null

    /** Начислить оплату исполнителю; по оплаченной смене — сразу выплатить по СБП. */
    private fun addPayout(stored: DemoBooking, amount: Int) {
        val shift = shifts[stored.record.shiftId]?.shift ?: return
        val id = store.makeId()
        payouts[id] = DemoPayout(Payout(id, amount, PayoutStatus.PENDING, clock(),
            shift = PayoutShift(shift.id, shift.title, shift.startsAt)), stored.workerId, stored.record.id)
        executePayout(id)
    }

    /** Автоматическая выплата: в демо проходит сразу, если исполнитель указал банк. */
    private fun executePayout(id: Int) {
        val entry = payouts[id] ?: return
        if (entry.payout.status != PayoutStatus.PENDING) return
        val shift = entry.bookingId?.let { bookings[it] }?.let { shifts[it.record.shiftId] }?.shift ?: return
        if (!escrow.enabled || !shift.funded) return
        val bank = allPeople().firstOrNull { it.id == entry.workerId }?.profile?.payoutBank
        val hasMethod = entry.workerId == USER_ID && purse.hasActive(MethodPurpose.PAYOUT)
        payouts[id] = if (bank.isNullOrBlank() && !hasMethod) {
            entry.copy(payout = entry.payout.copy(error = DemoStore.NO_BANK))
        } else {
            entry.copy(payout = entry.payout.copy(status = PayoutStatus.PAID, paidAt = clock(), error = null))
        }
    }

    private fun guaranteedForMe(): Int = bookings.values
        .filter { it.workerId == USER_ID && it.record.status.isActive && disputeFor(it.record.id)?.status != DisputeStatus.OPEN }
        .mapNotNull { shifts[it.record.shiftId]?.shift }
        .filter { escrow.enabled && it.funded }
        .sumOf { it.pay }

    private fun adminDispute(dispute: Dispute): AdminDispute? {
        val stored = bookings[dispute.bookingId] ?: return null
        val owned = shifts[stored.record.shiftId] ?: return null
        val shift = owned.shift
        val everyone = allPeople()
        fun participant(id: Long) = everyone.firstOrNull { it.id == id }?.let { p ->
            DisputeParticipant(p.id, if (p.profile.isEmployer) p.profile.displayName else p.profile.fullName, p.profile.phone)
        }
        return AdminDispute(
            dispute = dispute,
            booking = DisputeBooking(stored.record.id, stored.record.status, stored.record.checkinAt, stored.record.checkoutAt),
            shift = DisputeShift(shift.id, shift.title, shift.city, shift.address, shift.startsAt, shift.endsAt, shift.pay, shift.funded),
            worker = participant(stored.workerId), employer = participant(owned.ownerId),
        )
    }

    private fun allPeople(): List<DemoPerson> = buildList {
        addAll(people.values)
        val profile = me.profile
        if (profile != null && me.registered) add(DemoPerson(USER_ID, profile, ""))
    }

    private fun save(person: DemoPerson) {
        if (person.id == USER_ID) me = me.copy(profile = person.profile) else people[person.id] = person
    }

    private fun requirePendingEmployer(id: Long): DemoPerson {
        val person = people[id]
        if (person == null || !person.profile.isEmployer || person.profile.verified || person.profile.blocked) {
            throw error(404, "not_found", "Заявка компании не найдена.")
        }
        return person
    }

    private fun adminUser(person: DemoPerson): AdminUser = AdminUser(
        id = person.id, role = person.profile.role, fullName = person.profile.fullName,
        companyName = person.profile.companyName, phone = person.profile.phone, region = person.profile.region,
        city = person.profile.city, inn = person.inn, verified = person.profile.verified, blocked = person.profile.blocked,
        strikes = person.profile.strikes, rating = person.profile.rating, ratingCount = person.profile.ratingCount,
        tax = person.profile.tax, company = person.profile.company,
    )

    private fun adminPayout(entry: DemoPayout): AdminPayout {
        val person = if (entry.workerId == USER_ID) allPeople().firstOrNull { it.id == USER_ID } else people[entry.workerId]
        return AdminPayout(
            id = entry.payout.id, amount = entry.payout.amount, status = entry.payout.status,
            createdAt = entry.payout.createdAt, paidAt = entry.payout.paidAt, shift = entry.payout.shift,
            worker = AdminPayoutWorker(
                id = entry.workerId, name = person?.profile?.fullName ?: "Исполнитель",
                phone = person?.profile?.phone ?: "", bank = person?.profile?.payoutBank, inn = person?.inn ?: "",
            ),
        )
    }

    // endregion
}
