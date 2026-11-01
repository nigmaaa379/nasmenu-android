package ru.nasmenu.app

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.model.PayoutStatus
import ru.nasmenu.core.model.ShiftStatus
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Фича 12: работодатель — публикация смены, код отметки, подтверждение, невыход, оценка, отмена. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, qualifiers = "w411dp-h891dp")
class EmployerUiTest {
    @get:Rule
    val rule = createComposeRule()

    private val w = TestWorld()
    private val employer = w.employer(name = "ООО «Таврида»").also { w.login(it) }
    private val worker = w.worker(name = "Анна Ковальчук")

    private fun workedShift(): Pair<Long, Long> {
        val shift = w.shift(employer, w.draft(startsIn = 2, pay = 3000))
        val booking = w.app.bookings.book(worker.id, shift.id)
        w.clock.set(shift.startsAt.minusMinutes(5))
        w.app.attendance.checkInByCode(worker.id, booking.id, shift.checkinCode)
        w.clock.set(shift.endsAt)
        w.app.attendance.checkOut(worker.id, booking.id)
        return shift.id to booking.id
    }

    @Test
    fun `публикация смены через форму`() {
        rule.launch(w)
        rule.waitDesc("Новая смена")
        rule.onNode(androidx.compose.ui.test.hasContentDescription("Новая смена")).performClick()
        rule.waitText("Опубликовать смену")

        rule.type("Название", "Грузчик на склад")
        rule.type("Оплата за смену, ₽", "100")
        rule.field("Мест").performScrollTo().performTextClearance()
        rule.type("Мест", "3")
        rule.type("Адрес", "ул. Промышленная, 12")
        rule.text("Опубликовать смену").performClick()
        rule.waitText("Оплата: от 300 до 50000.")

        rule.field("Оплата за смену, ₽").performScrollTo().performTextClearance()
        rule.type("Оплата за смену, ₽", "3000")
        rule.text("Опубликовать смену").performClick()
        rule.waitText("Укажите место смены", substring = true)

        rule.type("Ссылка на точку или координаты", "https://yandex.ru/maps/?ll=34.1020%2C44.9520&z=16")
        rule.waitText("44.95200, 34.10200", substring = true)
        rule.text("Опубликовать смену").performClick()

        rule.waitText("Код отметки", substring = true)
        val shift = w.app.shifts.listForEmployer(employer.id).single()
        assertEquals("Грузчик на склад", shift.title)
        assertEquals(3000, shift.pay)
        assertEquals(3, shift.slots)
        assertEquals(w.clock.now().toLocalDate().plusDays(1).atTime(9, 0), shift.startsAt)
        rule.waitText(shift.checkinCode)
        assertTrue(w.app.notices.forUser(worker.id).any { it.kind == NoticeKind.NEW_SHIFT && it.shiftId == shift.id })
    }

    @Test
    fun `подтверждение отработанной смены и оценка исполнителя`() {
        val (shiftId, bookingId) = workedShift()
        rule.launch(w)
        rule.waitText("Подтвердить")
        rule.text("Подтвердить").performClick()
        rule.waitText("Анна Ковальчук")
        assertTrue(rule.onAllNodesWithTextCount("Подтвердить") >= 2, "вкладка и кнопка в карточке")
        rule.text("Состав смены").performClick()
        rule.waitText("Ждёт подтверждения")
        rule.text("Подтвердить").performScrollTo().performClick()
        rule.waitText("Смена подтверждена", substring = true)
        assertEquals(BookingStatus.COMPLETED, w.app.bookings.require(bookingId).status)
        assertEquals(PayoutStatus.PENDING, assertNotNull(w.app.payouts.forBooking(bookingId)).status)

        rule.waitText("Оценить")
        rule.text("Оценить").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Оценка 5").performClick()
        rule.onNode(androidx.compose.ui.test.hasText("Оценить") and isDialogButton()).performClick()
        rule.waitText("Спасибо за оценку!")
        assertEquals(5.0, w.app.users.require(worker.id).rating)
        assertTrue(w.app.shifts.require(shiftId).booked >= 1)
    }

    @Test
    fun `невыход после закрытия окна отметки`() {
        val shift = w.shift(employer, w.draft(startsIn = 2))
        val booking = w.app.bookings.book(worker.id, shift.id)
        w.clock.set(shift.startsAt.plusMinutes(61))
        rule.launch(w)
        rule.waitText("Сборщик заказов")
        rule.onNodeWithContentDescription("Смена Сборщик заказов").performClick()
        rule.waitText("Не вышел")
        rule.text("Не вышел").performScrollTo().performClick()
        rule.waitText("Отметить невыход?")
        rule.onNode(androidx.compose.ui.test.hasText("Не вышел") and isDialogButton()).performClick()
        rule.waitText("Отмечен невыход", substring = true)
        assertEquals(BookingStatus.NO_SHOW, w.app.bookings.require(booking.id).status)
        assertEquals(1, w.app.users.require(worker.id).strikes)
    }

    @Test
    fun `отмена смены уведомляет записанных без штрафа`() {
        val shift = w.shift(employer)
        val booking = w.app.bookings.book(worker.id, shift.id)
        w.container.plan(booking, shift)
        rule.launch(w)
        rule.waitText("Сборщик заказов")
        rule.onNodeWithContentDescription("Смена Сборщик заказов").performClick()
        rule.waitText("Отменить смену")
        rule.text("Отменить смену").performClick()
        rule.waitText("Записано: 1", substring = true)
        rule.onNode(androidx.compose.ui.test.hasText("Отменить смену") and isDialogButton()).performClick()
        rule.waitText("Смена отменена", substring = true)
        assertEquals(ShiftStatus.CANCELLED, w.app.shifts.require(shift.id).status)
        assertEquals(BookingStatus.SHIFT_CANCELLED, w.app.bookings.require(booking.id).status)
        assertEquals(0, w.app.users.require(worker.id).strikes)
        assertTrue(w.app.notices.forUser(worker.id).any { it.kind == NoticeKind.SHIFT_CANCELLED })
        assertTrue("b${booking.id}-remind" in w.scheduler.cancelled)
    }
}

/** Кнопка внутри диалога (отдельное окно поверх экрана). */
fun isDialogButton(): androidx.compose.ui.test.SemanticsMatcher =
    androidx.compose.ui.test.hasClickAction() and androidx.compose.ui.test.hasAnyAncestor(androidx.compose.ui.test.isDialog())
