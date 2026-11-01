package ru.nasmenu.core.net

import ru.nasmenu.core.model.*

enum class BookingScope(val wire: String) { ACTIVE("active"), ALL("all") }

/** Все операции сервиса «На смену». Реализации: [SmenaClient] (HTTP) и [ru.nasmenu.core.demo.DemoApi] (демо, превью, тесты). */
interface SmenaApi {
    // Вход
    suspend fun startLogin(): LoginStart
    /** Опрос входа: [LoginPoll.Pending], пока пользователь не подтвердил вход в боте. */
    suspend fun pollLogin(id: String, secret: String): LoginPoll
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
    /** Создать оплату смены; в ответе — ссылка на страницу оплаты или уже оплаченная смена. */
    suspend fun startFunding(shiftId: Int): FundingState
    /** Спор по записи: деньги замораживаются до решения поддержки. */
    suspend fun openDispute(bookingId: Int, reason: String, comment: String): DisputeOpened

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
}
