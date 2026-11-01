package ru.nasmenu.app

import android.Manifest
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import ru.nasmenu.app.ui.DeepLink
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.reference.Category
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Фича 11: исполнитель — поиск, запись, отмена, отметка прихода, завершение, заработок, входящие. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, qualifiers = "w411dp-h891dp")
class WorkerUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val w = TestWorld()
    private val employer = w.employer(name = "ООО «Таврида»")
    private val worker = w.worker().also { w.login(it) }

    private fun openMyShifts() {
        rule.waitText("Мои смены")
        rule.text("Мои смены").performClick()
        rule.waitText("Предстоящие", substring = true)
    }

    @Test
    fun `запись на смену и бесплатная отмена`() {
        val shift = w.shift(employer)
        rule.launch(w)
        rule.waitText("Сборщик заказов")
        rule.onNodeWithContentDescription("Смена Сборщик заказов").performClick()
        rule.waitText("Записаться", substring = true)
        rule.text("Записаться", substring = true).performClick()
        rule.waitText("Вы записаны!", substring = true)
        val booking = assertNotNull(w.app.bookings.current(worker.id, shift.id))
        assertEquals(BookingStatus.BOOKED, booking.status)
        assertTrue(w.scheduler.scheduled.containsKey("b${booking.id}-remind"), "напоминание запланировано")

        rule.text("Отменить").performClick()
        rule.waitText("Отменить запись?")
        rule.waitText("отмена бесплатная", substring = true)
        rule.text("Отменить запись").performClick()
        rule.waitText("Запись отменена без штрафа.")
        assertEquals(BookingStatus.CANCELLED, w.app.bookings.require(booking.id).status)
        assertTrue(w.scheduler.scheduled.keys.none { it.startsWith("b${booking.id}-") }, "расписание снято")
    }

    @Test
    fun `поздняя отмена честно предупреждает о штрафе`() {
        val shift = w.shift(employer, w.draft(startsIn = 5))
        w.app.bookings.book(worker.id, shift.id)
        rule.launch(w)
        openMyShifts()
        rule.text("Отменить").performClick()
        rule.waitText("будет штраф (1 из 3)", substring = true)
        rule.text("Отменить со штрафом").performClick()
        rule.waitText("Начислен штраф", substring = true)
        assertEquals(1, w.app.users.require(worker.id).strikes)
    }

    @Test
    fun `отметка по коду и завершение смены`() {
        val shift = w.shift(employer, w.draft(startsIn = 2))
        val booking = w.app.bookings.book(worker.id, shift.id)
        w.clock.set(shift.startsAt.minusMinutes(10))
        rule.launch(w)
        openMyShifts()
        rule.text("Отметиться").performClick()
        rule.waitText("Отметить приход")
        val wrong = if (shift.checkinCode == "0000") "1111" else "0000"
        rule.onNode(hasSetTextAction()).performTextInput(wrong)
        rule.text("Отметиться по коду").performClick()
        rule.waitText("Неверный код", substring = true)

        rule.text("Отметиться").performClick()
        rule.waitText("Отметить приход")
        rule.onNode(hasSetTextAction()).performTextInput(shift.checkinCode)
        rule.text("Отметиться по коду").performClick()
        rule.waitText("Приход отмечен", substring = true)
        assertEquals(BookingStatus.CHECKED_IN, w.app.bookings.require(booking.id).status)
        assertTrue(w.scheduler.scheduled.containsKey("b${booking.id}-confirm"), "автоподтверждение запланировано")

        w.clock.set(shift.endsAt)
        rule.waitText("Завершить смену")
        rule.text("Завершить смену").performClick()
        rule.waitText("Смена завершена", substring = true)
        assertEquals(BookingStatus.CHECKED_OUT, w.app.bookings.require(booking.id).status)
    }

    @Test
    fun `геоотметка - подменённая позиция отклоняется, настоящая принимается`() {
        shadowOf(w.context).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        val shift = w.shift(employer, w.draft(startsIn = 2))
        val booking = w.app.bookings.book(worker.id, shift.id)
        w.clock.set(shift.startsAt.minusMinutes(5))
        w.location.at(shift.lat, shift.lon, mock = true)
        rule.launch(w)
        openMyShifts()
        rule.text("Отметиться").performClick()
        rule.text("Я на месте — по геопозиции").performClick()
        rule.waitText("Геопозиция подменена", substring = true)
        assertEquals(BookingStatus.BOOKED, w.app.bookings.require(booking.id).status)

        w.location.at(shift.lat + 0.0005, shift.lon) // ~55 м от точки
        rule.text("Отметиться").performClick()
        rule.text("Я на месте — по геопозиции").performClick()
        rule.waitText("Приход отмечен", substring = true)
        assertEquals(BookingStatus.CHECKED_IN, w.app.bookings.require(booking.id).status)
        assertEquals(2, w.location.calls)
    }

    @Test
    fun `заработок и банк для выплат`() {
        val shift = w.shift(employer, w.draft(startsIn = 2, pay = 3200))
        val booking = w.app.bookings.book(worker.id, shift.id)
        w.clock.set(shift.startsAt.minusMinutes(5))
        w.app.attendance.checkInByCode(worker.id, booking.id, shift.checkinCode)
        w.clock.set(shift.endsAt)
        w.app.attendance.checkOut(worker.id, booking.id)
        w.app.attendance.confirm(employer.id, booking.id)

        rule.launch(w)
        rule.waitText("Заработок")
        rule.text("Заработок").performClick()
        rule.waitText("К выплате", substring = true)
        rule.waitText("3\u00A0200\u00A0₽", substring = true)
        rule.text("Укажите банк для выплат").performClick()
        rule.waitText("Банк для выплат")
        rule.onNode(hasSetTextAction()).performTextClearance()
        rule.onNode(hasSetTextAction()).performTextInput("Сбербанк")
        rule.text("Сохранить").performClick()
        rule.waitText("Банк для выплат сохранён")
        assertEquals("Сбербанк", w.app.users.require(worker.id).payoutBank)
    }

    @Test
    fun `фильтр по категориям и смена города`() {
        w.shift(employer)
        w.app.shifts.create(employer.id, w.draft(startsIn = 30).copy(title = "Горничная в отель", category = Category.HOSPITALITY))
        rule.launch(w)
        rule.waitText("Горничная в отель")
        rule.waitText("Сборщик заказов")
        rule.text(Category.HOSPITALITY.title).performClick()
        rule.waitGone("Сборщик заказов")
        rule.waitText("Горничная в отель")

        rule.text("Все").performClick()
        rule.waitText("Сборщик заказов")
        rule.text("Симферополь").performClick()
        rule.waitText("Ваш город")
        rule.text("Ялта").performClick()
        rule.waitText("Открытых смен пока нет")
        assertEquals("Ялта", w.app.users.require(worker.id).city)
    }

    @Test
    fun `входящие и переход по уведомлению`() {
        val shift = w.shift(employer) // рассылка «Новая смена»
        rule.launch(w)
        rule.waitText("Смены рядом")
        rule.onNodeWithContentDescription("Уведомления").performClick()
        rule.waitText("Новая смена: Сборщик заказов")
        rule.text("Новая смена: Сборщик заказов").performClick()
        rule.waitText("Записаться", substring = true)
        assertEquals(0, w.app.notices.unreadCount(worker.id))

        // Ссылка из системного уведомления открывает нужную смену.
        rule.onNodeWithContentDescription("Назад").performClick()
        rule.onNodeWithContentDescription("Назад").performClick()
        rule.waitText("Смены рядом")
        w.deepLink.value = DeepLink(worker.id, shift.id)
        rule.waitText("Записаться", substring = true)
        rule.waitUntil(5_000) { w.deepLink.value == null }
    }
}
