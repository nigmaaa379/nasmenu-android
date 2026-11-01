package ru.nasmenu.core.service

import ru.nasmenu.core.Clock
import ru.nasmenu.core.Format
import ru.nasmenu.core.Rules
import ru.nasmenu.core.Store
import ru.nasmenu.core.fail
import ru.nasmenu.core.model.Booking
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.BookingView
import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.model.RosterEntry
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.ShiftStatus
import ru.nasmenu.core.model.User
import ru.nasmenu.core.model.toModel
import ru.nasmenu.core.util.toDb
import ru.nasmenu.core.util.toLocal
import java.time.Duration
import java.time.LocalDateTime

data class CancelResult(val booking: Booking, val shift: Shift, val late: Boolean, val worker: User)

/** Что будет при отмене записи прямо сейчас — показываем до подтверждения. */
data class CancelPreview(val late: Boolean, val strikesAfter: Int, val blocksAccount: Boolean)

class BookingService(
    private val store: Store,
    private val clock: Clock,
    private val rules: Rules,
    private val users: UserService,
    private val shifts: ShiftService,
    private val notices: NoticeService,
    private val ratingCheck: (fromId: Long, booking: Booking, shift: Shift) -> Boolean,
) {
    private val q get() = store.db.bookingsQueries

    fun get(id: Long): Booking? = store.read { q.byId(id).executeAsOneOrNull()?.toModel() }

    fun require(id: Long): Booking = get(id) ?: fail("Запись не найдена.")

    fun requireOwn(workerId: Long, bookingId: Long): Booking {
        val booking = require(bookingId)
        if (booking.workerId != workerId) fail("Запись не найдена.") // не раскрываем чужие записи
        return booking
    }

    /** Последняя запись исполнителя на смену (для карточки смены). */
    fun current(workerId: Long, shiftId: Long): Booking? =
        store.read { q.currentForWorkerAndShift(shiftId, workerId).executeAsOneOrNull()?.toModel() }

    // --- запись ---------------------------------------------------------------------------------
    fun book(workerId: Long, shiftId: Long): Booking {
        val (booking, shift, worker) = store.write {
            val worker = users.require(workerId)
            if (!worker.isWorker) fail("Записываться на смены могут только исполнители.")
            if (worker.blocked) fail("Аккаунт заблокирован за отмены или невыходы. Напишите в поддержку.")
            val shift = shifts.require(shiftId)
            val now = clock.now()
            if (shift.status != ShiftStatus.OPEN) fail("Смена отменена работодателем.")
            if (Duration.between(now, shift.startsAt) < Duration.ofMinutes(rules.minBookBeforeMin.toLong())) {
                fail("Запись на эту смену уже закрыта.")
            }
            if (shift.employerId == workerId) fail("Нельзя записаться на собственную смену.")
            if (q.countDuplicate(shiftId, workerId).executeAsOne() > 0) fail("Вы уже записаны на эту смену.")
            q.overlap(workerId, shift.endsAt.toDb(), shift.startsAt.toDb()).executeAsOneOrNull()?.let {
                fail("Пересекается с другой вашей сменой: «$it».")
            }
            // Проверка мест и вставка — в одной транзакции под общим замком: последнее место
            // не достанется двоим.
            if (q.countCounted(shiftId).executeAsOne() >= shift.slots) fail("Свободных мест не осталось.")
            q.insert(shiftId, workerId, now.toDb())
            Triple(require(store.lastId()), shifts.require(shiftId), worker)
        }
        notices.send(
            shift.employerId, NoticeKind.BOOKED, "Новый исполнитель: ${shift.title}",
            "${worker.fullName} записался на ${Format.dateTime(shift.startsAt)}. " +
                "Свободно мест: ${shift.freeSlots} из ${shift.slots}.",
            shiftId = shift.id, bookingId = booking.id,
        )
        return booking
    }

    // --- отмены ---------------------------------------------------------------------------------
    fun cancelPreview(workerId: Long, bookingId: Long): CancelPreview {
        val booking = requireOwn(workerId, bookingId)
        val shift = shifts.require(booking.shiftId)
        val worker = users.require(workerId)
        val late = isLate(shift, clock.now())
        val strikes = worker.strikes + if (late) 1 else 0
        return CancelPreview(late, strikes, late && strikes >= rules.maxStrikes)
    }

    private fun isLate(shift: Shift, now: LocalDateTime): Boolean =
        Duration.between(now, shift.startsAt) < Duration.ofHours(rules.freeCancelHours.toLong())

    fun cancelByWorker(workerId: Long, bookingId: Long): CancelResult {
        val result = store.write {
            val booking = requireOwn(workerId, bookingId)
            if (booking.status != BookingStatus.BOOKED) fail("Эту запись уже нельзя отменить.")
            val shift = shifts.require(booking.shiftId)
            val now = clock.now()
            if (!now.isBefore(shift.startsAt)) fail("Смена уже началась — отменить запись нельзя.")
            val late = isLate(shift, now)
            val status = if (late) BookingStatus.LATE_CANCEL else BookingStatus.CANCELLED
            q.cancel(status.code, now.toDb(), bookingId)
            if (store.changes() != 1L) fail("Эту запись уже нельзя отменить.")
            val worker = if (late) users.addStrike(workerId) else users.require(workerId)
            CancelResult(require(bookingId), shifts.require(shift.id), late, worker)
        }
        notices.send(
            result.shift.employerId, NoticeKind.CANCELLED_BY_WORKER, "Отмена записи: ${result.shift.title}",
            "${result.worker.fullName} отменил(а) запись на ${Format.dateTime(result.shift.startsAt)}. " +
                "Место снова доступно в поиске.",
            shiftId = result.shift.id, bookingId = bookingId,
        )
        if (result.worker.blocked) {
            notices.send(workerId, NoticeKind.BLOCKED, "Аккаунт заблокирован",
                "${rules.maxStrikes} поздние отмены или невыхода. Напишите в поддержку, чтобы разобраться.")
        }
        return result
    }

    /** Отмена смены работодателем. Записанные исполнители получают уведомление, штрафа нет. */
    fun cancelShift(employerId: Long, shiftId: Long): List<Long> {
        val (shift, workerIds) = store.write {
            val shift = shifts.require(shiftId)
            if (shift.employerId != employerId) fail("Смена не найдена.")
            if (shift.status != ShiftStatus.OPEN) fail("Смена уже отменена или закрыта.")
            val now = clock.now()
            if (!now.isBefore(shift.startsAt)) fail("Смена уже началась — отменить её нельзя.")
            val ids = q.bookedWorkerIds(shiftId).executeAsList()
            store.db.shiftsQueries.setStatusFromOpen(ShiftStatus.CANCELLED.code, shiftId)
            q.cancelForShift(now.toDb(), shiftId)
            shift to ids
        }
        for (id in workerIds) {
            notices.send(
                id, NoticeKind.SHIFT_CANCELLED, "Смена отменена: ${shift.title}",
                "Работодатель отменил смену ${Format.dateTime(shift.startsAt)}. Штрафа нет — подберите другую смену.",
                shiftId = shift.id,
            )
        }
        return workerIds
    }

    // --- запросы --------------------------------------------------------------------------------
    fun listForWorker(workerId: Long, activeOnly: Boolean = true, limit: Long = 50): List<BookingView> {
        val bookings = store.read {
            (if (activeOnly) q.activeForWorker(workerId, limit) else q.historyForWorker(workerId, limit))
                .executeAsList().map { it.toModel() }
        }
        return bookings.map { b ->
            val shift = shifts.require(b.shiftId)
            BookingView(b, shift, canRate = ratingCheck(workerId, b, shift))
        }
    }

    /** Записи, которым пора напомнить о смене. Флаг ставится атомарно — напоминание приходит один раз. */
    fun claimDueReminders(): List<BookingView> = store.write {
        val now = clock.now()
        val soon = now.plusMinutes(rules.reminderBeforeMin.toLong())
        q.dueReminders(now.toDb(), soon.toDb()).executeAsList().mapNotNull { id ->
            q.claimReminder(id)
            if (store.changes() == 1L) {
                val booking = require(id)
                BookingView(booking, shifts.require(booking.shiftId))
            } else null
        }
    }

    fun roster(employerId: Long, shiftId: Long): List<RosterEntry> {
        val shift = shifts.require(shiftId)
        if (shift.employerId != employerId) fail("Смена не найдена.")
        val bookings = store.read { q.roster(shiftId).executeAsList().map { it.toModel() } }
        return bookings.mapNotNull { b ->
            val worker = users.getAny(b.workerId) ?: return@mapNotNull null
            RosterEntry(b, worker, canRate = ratingCheck(employerId, b, shift))
        }
    }

    /** Будущие записи исполнителя — чтобы приложение запланировало напоминания. */
    fun upcomingForWorker(workerId: Long): List<Pair<Long, LocalDateTime>> = store.read {
        q.upcomingBookedForWorker(workerId, clock.now().toDb()).executeAsList().map {
            it.id to it.starts_at.toLocal()
        }
    }
}
