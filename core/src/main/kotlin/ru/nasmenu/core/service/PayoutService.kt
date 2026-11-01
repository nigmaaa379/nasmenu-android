package ru.nasmenu.core.service

import ru.nasmenu.core.Clock
import ru.nasmenu.core.Format
import ru.nasmenu.core.Store
import ru.nasmenu.core.fail
import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.model.Payout
import ru.nasmenu.core.model.PayoutView
import ru.nasmenu.core.model.toModel
import ru.nasmenu.core.util.toDb

data class Earnings(val pending: Int, val paid: Int, val month: Int, val completed: Int, val recent: List<PayoutView>)

data class PendingSummary(val count: Int, val total: Int)

/**
 * Выплаты исполнителям: начисление после подтверждения смены и отметка «выплачено».
 * Денежные переводы приложение не проводит: администратор переводит по СБП
 * (номер телефона исполнителя + банк) и отмечает выплату. Номера карт не храним.
 */
class PayoutService(
    private val store: Store,
    private val clock: Clock,
    private val users: UserService,
    private val shifts: ShiftService,
    private val notices: NoticeService,
) {
    private val q get() = store.db.payoutsQueries

    companion object {
        val CSV_HEADER = listOf(
            "ID выплаты", "Начислено", "Дата смены", "Смена", "Исполнитель", "ИНН", "Телефон (СБП)", "Банк", "Сумма, ₽",
        )
        private val FORMULA_PREFIXES = charArrayOf('=', '+', '-', '@', '\t', '\r')

        /** Защита от формульных инъекций при открытии выгрузки в Excel (OWASP CSV Injection). */
        fun csvSafe(value: Any?): String {
            val text = value?.toString() ?: ""
            return if (text.isNotEmpty() && text[0] in FORMULA_PREFIXES) "'$text" else text
        }

        private fun csvCell(value: Any?): String {
            val text = csvSafe(value)
            return if (text.any { it == ';' || it == '"' || it == '\n' || it == '\r' }) {
                "\"" + text.replace("\"", "\"\"") + "\""
            } else text
        }
    }

    private fun view(p: Payout): PayoutView {
        val booking = store.read { store.db.bookingsQueries.byId(p.bookingId).executeAsOne() }
        // Без фильтра deleted: история выплат сохраняется и для обезличенных аккаунтов.
        return PayoutView(p, shifts.require(booking.shift_id), users.getAny(p.workerId)!!)
    }

    fun get(id: Long): PayoutView? = store.read { q.byId(id).executeAsOneOrNull()?.toModel() }?.let(::view)

    fun forBooking(bookingId: Long): Payout? = store.read { q.byBooking(bookingId).executeAsOneOrNull()?.toModel() }

    fun earnings(workerId: Long, recent: Long = 20): Earnings {
        val monthStart = clock.now().toLocalDate().withDayOfMonth(1).atStartOfDay()
        val (row, payouts) = store.read {
            q.earnings(monthStart.toDb(), workerId).executeAsOne() to
                q.forWorker(workerId, recent).executeAsList().map { it.toModel() }
        }
        return Earnings(
            pending = row.pending.toInt(), paid = row.paid.toInt(), month = row.month.toInt(),
            completed = row.completed.toInt(), recent = payouts.map(::view),
        )
    }

    fun pendingSummary(): PendingSummary = store.read {
        q.pendingSummary().executeAsOne().let { PendingSummary(it.n.toInt(), it.total.toInt()) }
    }

    fun listPending(limit: Long = 200): List<PayoutView> =
        store.read { q.pending(limit).executeAsList().map { it.toModel() } }.map(::view)

    fun markPaid(payoutId: Long, paidBy: String = "admin"): PayoutView {
        val view = store.write {
            q.markPaid(clock.now().toDb(), paidBy, payoutId)
            val changed = store.changes()
            val view = get(payoutId) ?: fail("Выплата не найдена.")
            if (changed != 1L) fail("Выплата уже отмечена как переведённая.")
            view
        }
        notices.send(
            view.worker.id, NoticeKind.PAID, "Выплата ${Format.money(view.payout.amount)} отправлена",
            "За смену «${view.shift.title}» ${Format.date(view.shift.startsAt)} — по СБП на ${Format.phone(view.worker.phone)}. " +
                "Проверьте поступление в банке.",
            shiftId = view.shift.id, bookingId = view.payout.bookingId,
        )
        return view
    }

    /** CSV для бухгалтерии: «;» и BOM — чтобы Excel открыл кириллицу. Возвращает текст и число строк. */
    fun exportPendingCsv(): Pair<String, Int> {
        val views = listPending(limit = 10_000).reversed() // от старых к новым
        val sb = StringBuilder("\uFEFF")
        sb.append(CSV_HEADER.joinToString(";") { csvCell(it) }).append("\r\n")
        for (v in views) {
            val cells = listOf(
                v.payout.id, Format.fullDate(v.payout.createdAt), Format.fullDate(v.shift.startsAt), v.shift.title,
                v.worker.fullName, v.worker.inn, v.worker.phone, v.worker.payoutBank ?: "", v.payout.amount,
            )
            sb.append(cells.joinToString(";") { csvCell(it) }).append("\r\n")
        }
        return sb.toString() to views.size
    }
}
