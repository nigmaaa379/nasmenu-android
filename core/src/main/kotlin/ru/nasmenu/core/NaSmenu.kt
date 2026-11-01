package ru.nasmenu.core

import ru.nasmenu.core.service.AttendanceService
import ru.nasmenu.core.service.BookingService
import ru.nasmenu.core.service.DemoSeeder
import ru.nasmenu.core.service.Maintenance
import ru.nasmenu.core.service.NoticeService
import ru.nasmenu.core.service.PayoutService
import ru.nasmenu.core.service.RatingService
import ru.nasmenu.core.service.ShiftService
import ru.nasmenu.core.service.StatsService
import ru.nasmenu.core.service.UserService
import java.security.SecureRandom
import java.util.Random

/** Точка сборки бизнес-логики: все сервисы над одной базой, часами и правилами. */
class NaSmenu(
    val store: Store,
    val clock: Clock = MoscowClock,
    val rules: Rules = Rules(),
    random: Random = SecureRandom(),
    onError: (String, Throwable) -> Unit = { _, _ -> },
) {
    val notices = NoticeService(store, clock)
    val users = UserService(store, clock, rules, notices)
    val shifts = ShiftService(store, clock, rules, users, notices, random)
    val ratings = RatingService(store, clock, rules, notices)
    val bookings = BookingService(store, clock, rules, users, shifts, notices, ratings::canRate)
    val attendance = AttendanceService(store, clock, rules, users, shifts, bookings, notices)
    val payouts = PayoutService(store, clock, users, shifts, notices)
    val stats = StatsService(store, clock)
    val maintenance = Maintenance(rules, bookings, attendance, shifts, notices, onError)
    val demo = DemoSeeder(store, clock, users, random)
}
