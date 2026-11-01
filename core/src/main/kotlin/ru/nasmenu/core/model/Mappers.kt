package ru.nasmenu.core.model

import ru.nasmenu.core.db.Bookings
import ru.nasmenu.core.db.Notices
import ru.nasmenu.core.db.Payouts
import ru.nasmenu.core.db.ShiftView
import ru.nasmenu.core.db.Users
import ru.nasmenu.core.reference.Category
import ru.nasmenu.core.util.toLocal
import ru.nasmenu.core.util.toLocalOrNull
import java.time.LocalDate

internal fun Users.toModel() = User(
    id = id,
    role = Role.of(role),
    fullName = full_name,
    phone = phone,
    region = region,
    city = city,
    inn = inn,
    birthDate = birth_date?.let(LocalDate::parse),
    companyName = company_name,
    verified = verified != 0L,
    blocked = blocked != 0L,
    strikes = strikes.toInt(),
    notifyNew = notify_new != 0L,
    ratingSum = rating_sum.toInt(),
    ratingCount = rating_count.toInt(),
    payoutBank = payout_bank,
    deleted = deleted != 0L,
    demo = demo != 0L,
    createdAt = created_at.toLocal(),
)

internal fun ShiftView.toModel() = Shift(
    id = id,
    employerId = employer_id,
    title = title,
    category = Category.fromCode(category) ?: Category.WAREHOUSE,
    region = region,
    city = city,
    address = address,
    lat = lat,
    lon = lon,
    startsAt = starts_at.toLocal(),
    endsAt = ends_at.toLocal(),
    pay = pay.toInt(),
    slots = slots.toInt(),
    description = description,
    status = ShiftStatus.of(status),
    checkinCode = checkin_code,
    booked = booked.toInt(),
)

internal fun Bookings.toModel() = Booking(
    id = id,
    shiftId = shift_id,
    workerId = worker_id,
    status = BookingStatus.of(status),
    createdAt = created_at.toLocal(),
    cancelledAt = cancelled_at.toLocalOrNull(),
    checkinAt = checkin_at.toLocalOrNull(),
    checkoutAt = checkout_at.toLocalOrNull(),
)

internal fun Payouts.toModel() = Payout(
    id = id,
    bookingId = booking_id,
    workerId = worker_id,
    amount = amount.toInt(),
    status = PayoutStatus.of(status),
    createdAt = created_at.toLocal(),
    paidAt = paid_at.toLocalOrNull(),
    paidBy = paid_by,
)

internal fun Notices.toModel() = Notice(
    id = id,
    userId = user_id,
    kind = runCatching { NoticeKind.valueOf(kind) }.getOrDefault(NoticeKind.NEW_SHIFT),
    title = title,
    body = body,
    shiftId = shift_id,
    bookingId = booking_id,
    createdAt = created_at.toLocal(),
    read = is_read != 0L,
)
