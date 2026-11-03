package ru.nasmenu.core.net

import ru.nasmenu.core.model.*

enum class BookingScope(val wire: String) { ACTIVE("active"), ALL("all") }

/** Все операции сервиса «На смену». Реализации: [SmenaClient] (HTTP) и [ru.nasmenu.core.demo.DemoApi] (демо, превью, тесты). */
interface SmenaApi {
    // Вход
    suspend fun startLogin(): LoginStart
    /**
     * Опрос или завершение входа: [LoginPoll.Pending], пока пользователь не подтвердил вход в боте.
     * [code] — код из возврата `nasmenu://auth` после Яндекс ID или VK ID.
     */
    suspend fun pollLogin(id: String, secret: String, code: String? = null): LoginPoll
    /** Отправить код на почту или по SMS. */
    suspend fun startOtp(channel: OtpChannel, destination: String): OtpChallenge
    /** Войти по коду; новый адрес или номер создаёт аккаунт. */
    suspend fun verifyOtp(id: String, code: String): SessionToken
    /** Начать вход через Яндекс ID или VK ID (`yandex`, `vk`). */
    suspend fun startOAuth(provider: String): OAuthStart
    suspend fun hasSession(): Boolean
    /** Завершает сессию локально и, если получится, отзывает токен на сервере. */
    suspend fun logout()

    // Профиль
    suspend fun meta(): Meta
    suspend fun me(): Me
    suspend fun registerWorker(registration: WorkerRegistration): Me
    suspend fun registerEmployer(registration: EmployerRegistration): Me
    suspend fun updateProfile(update: ProfileUpdate): Me
    suspend fun deleteAccount()

    // Налоговый статус и реквизиты
    /** Проверить статус самозанятого снова; [inn] — исправленный ИНН, пока статус не подтверждён. */
    suspend fun checkTaxStatus(inn: String? = null): Me
    /** Реквизиты своей компании; 404 — ещё не заполнены. */
    suspend fun company(): Company
    /** Заполнить или обновить реквизиты (ИНН после заполнения не меняется). */
    suspend fun updateCompany(requisites: CompanyRequisites): Me
    /** Автозаполнение по ИНН из ЕГРЮЛ/ЕГРИП; 503 `lookup_unavailable` — справочник не подключён. */
    suspend fun lookupCompany(inn: String): CompanyLookup
    suspend fun lookupBank(bik: String): BankLookup

    // Способы входа аккаунта
    suspend fun linkTelegram(): LoginStart
    suspend fun linkOAuth(provider: String): OAuthStart
    suspend fun linkOtp(channel: OtpChannel, destination: String): OtpChallenge
    suspend fun confirmLinkOtp(id: String, code: String): Identity
    suspend fun unlinkIdentity(id: Long)

    // Смены
    suspend fun shifts(city: String?, category: String?, limit: Int, offset: Int): Page<Shift>
    suspend fun shift(id: Int): ShiftDetail
    suspend fun createShift(draft: ShiftDraft): Shift
    suspend fun cancelShift(id: Int): ShiftCancellation
    suspend fun myShifts(includePast: Boolean): List<Shift>
    suspend fun roster(shiftId: Int): List<RosterEntry>

    // Записи
    suspend fun book(shiftId: Int): Booking
    suspend fun myBookings(scope: BookingScope, limit: Int): List<Booking>
    suspend fun cancelBooking(id: Int): BookingCancellation
    suspend fun checkIn(bookingId: Int, proof: CheckInProof): Booking
    suspend fun checkOut(bookingId: Int): Booking
    suspend fun confirm(bookingId: Int): BookingRecord
    suspend fun markNoShow(bookingId: Int): BookingRecord
    suspend fun rate(bookingId: Int, score: Int): RatingResult
    suspend fun earnings(): Earnings

    // Безопасная сделка
    /** Статус оплаты смены (экран оплаты опрашивает его, пока работодатель платит в браузере). */
    suspend fun funding(shiftId: Int): FundingState
    /**
     * Оплатить смену: на странице платёжного партнёра ([FundingSource.CHECKOUT]), сохранённой картой [methodId]
     * или с баланса компании. В ответе — ссылка на страницу оплаты (или подтверждения карты) либо уже оплаченная смена.
     */
    suspend fun startFunding(shiftId: Int, source: FundingSource = FundingSource.CHECKOUT, methodId: Int? = null): FundingState
    /** Спор по записи: деньги замораживаются до решения поддержки. */
    suspend fun openDispute(bookingId: Int, reason: String, comment: String): DisputeOpened

    // Кошелёк
    /** Деньги, способы оплаты и выплат, последние операции. */
    suspend fun wallet(): Wallet
    suspend fun walletTransactions(offset: Int, limit: Int = 50): Page<WalletTransaction>
    /** Банки — участники СБП для выбора в форме. */
    suspend fun sbpBanks(): List<String>
    /** Исполнитель: номер телефона и банк для выплат по СБП. */
    suspend fun addSbpPayout(phone: String, bank: String): PaymentMethod
    /** Исполнитель: ссылка на страницу ввода карты для выплат (карту вводят у платёжного партнёра). */
    suspend fun startPayoutCard(): CardLink
    /** Работодатель: привязка карты — в ответе ссылка на страницу подтверждения у платёжного партнёра. */
    suspend fun startCardBinding(): PaymentMethod
    suspend fun setDefaultMethod(id: Int): PaymentMethod
    suspend fun removeMethod(id: Int)
    /** Работодатель: счёт на пополнение баланса (оплачивается с расчётного счёта компании). */
    suspend fun createTopup(amount: Int): Topup
    suspend fun cancelTopup(id: Int): Topup

    // Тарифы и своя команда (компания)
    /** Тарифы, текущая подписка и баланс, из которого она оплачивается. */
    suspend fun tariffs(): TariffsState
    /** Сколько спишется с баланса при переходе на тариф [code] (с зачётом остатка текущего периода). */
    suspend fun previewTariff(code: String, points: Int = 1): TariffPreview
    /** Перейти на тариф: платный оплачивается с баланса сразу, переход на более дешёвый — со следующего периода. */
    suspend fun changeTariff(code: String, points: Int = 1): TariffsState
    /** Автопродление с карты компании: `methodId` — какая карта (по умолчанию основная). 409 — карты нет. */
    suspend fun setAutopay(enabled: Boolean, methodId: Int? = null): TariffsState
    /** Цена смены по тарифу компании до публикации. */
    suspend fun quoteShift(draft: ShiftDraft): ShiftQuote
    suspend fun team(): Team
    /** Новый код приглашения: старый перестаёт работать. */
    suspend fun regenerateTeamCode(): Team
    suspend fun removeTeamMember(workerId: Long): Team
    /** Предложить перейти в штат: плата за перевод списывается с баланса и вернётся при отказе. */
    suspend fun offerHire(workerId: Long, message: String = ""): HireOffer
    suspend fun cancelHireOffer(id: Int): HireOffer

    // Команды и уровень (исполнитель)
    suspend fun myTeams(): List<WorkerTeam>
    /** Вступить в команду компании по коду: до первой смены у неё — сразу ставка команды. */
    suspend fun joinTeam(code: String): TeamJoin
    suspend fun leaveTeam(employerId: Long): List<WorkerTeam>
    suspend fun hireOffers(): List<HireOffer>
    suspend fun decideHireOffer(id: Int, accept: Boolean): HireOffer
    suspend fun myLevel(): WorkerLevel
    /** «Получить сейчас»: выплата уходит сразу (1 %, «Надёжным» — бесплатно). */
    suspend fun instantPayout(payoutId: Int): Payout

    // Документы
    /** Документы пользователя: [kind] `null` — все виды. */
    suspend fun documents(kind: DocumentKind? = null, offset: Int = 0, limit: Int = 50): DocumentList
    suspend fun document(id: Int): Document
    /** Подписать акт простой электронной подписью. */
    suspend fun signDocument(id: Int): Document
    /** Короткоживущая ссылка на PDF для браузера. */
    suspend fun documentLink(id: Int): DocumentLink
    /** Принять оферту редакции [version] (из `me.offer`). */
    suspend fun acceptOffer(version: String): OfferAcceptance

    // Уведомления и поддержка
    /** Токен FCM этого устройства: сервер шлёт на него пуши аккаунта. [environment] — `production` или `sandbox`. */
    suspend fun registerDevice(
        token: String,
        environment: String = "production",
        appVersion: String = "",
        provider: String = PushProvider.FCM,
    ): PushDevice
    /** Выход или отключение уведомлений: пуши аккаунта на токен больше не идут. */
    suspend fun unregisterDevice(token: String)

    /** Отчёт о падении приложения (вход не обязателен). */
    suspend fun reportCrash(report: CrashReport): CrashAck
    /** Обращения пользователя, новые сверху. */
    suspend fun supportTickets(offset: Int = 0, limit: Int = 50): SupportTickets
    /** Обращение с перепиской; открытие отмечает ответ поддержки прочитанным. */
    suspend fun supportTicket(id: Int): SupportTicket
    suspend fun createSupportTicket(topic: String, message: String, subject: String = "", bookingId: Int? = null): SupportTicket
    /** Сообщение в обращение; закрытое обращение открывается снова. */
    suspend fun replySupport(id: Int, message: String): SupportTicket
    suspend fun closeSupportTicket(id: Int): SupportTicket

    // Администратор
    suspend fun adminStats(): AdminStats
    suspend fun pendingEmployers(): List<AdminUser>
    suspend fun verifyEmployer(id: Long): AdminUser
    suspend fun rejectEmployer(id: Long): AdminUser
    suspend fun setBlocked(userId: Long, blocked: Boolean): AdminUser
    suspend fun pendingPayouts(): PendingPayouts
    suspend fun markPayoutPaid(id: Int): AdminPayout
    suspend fun adminDisputes(scope: DisputeScope): AdminDisputes
    /** Решение спора: сколько из оплаты смены получает исполнитель (0…оплата смены). */
    suspend fun resolveDispute(id: Int, workerAmount: Int, comment: String): AdminDispute
    /** Счета на пополнение: [TopupStatus.AWAITING] — ждут сверки с банковской выпиской. */
    suspend fun adminTopups(status: TopupStatus = TopupStatus.AWAITING): List<Topup>
    /** Зачислить пополнение после поступления денег; [bankRef] — номер платёжного поручения. */
    suspend fun confirmTopup(id: Int, bankRef: String): Topup
    /** Обращения в поддержку: [status] `null` — все. */
    suspend fun adminSupport(status: SupportStatus? = SupportStatus.OPEN): AdminSupportList
    suspend fun adminSupportTicket(id: Int): AdminSupportTicket
    /** Ответ поддержки: придёт пользователю пушем и в Telegram. */
    suspend fun adminReplySupport(id: Int, message: String): AdminSupportTicket
    suspend fun adminCloseSupport(id: Int): AdminSupportTicket
}
