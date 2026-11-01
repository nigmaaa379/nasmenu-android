package ru.nasmenu.app

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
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
import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.model.PayoutStatus
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Фича 13: администратор — PIN, проверка компаний, выплаты и CSV, блокировки, статистика. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, qualifiers = "w411dp-h891dp")
class AdminUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val w = TestWorld()

    private fun enterPin(vararg values: String) {
        rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().indices.zip(values.toList()).forEach { (i, v) ->
            rule.onAllNodes(hasSetTextAction())[i].performTextInput(v)
        }
    }

    private fun openAdmin(pin: String = "2468") {
        w.container.session.setAdminPin(pin)
        w.container.session.lockAdmin()
        rule.launch(w)
        rule.waitText("АККАУНТЫ НА ЭТОМ УСТРОЙСТВЕ") // список грузится асинхронно и сдвигает кнопку
        rule.tap("Режим администратора")
        rule.waitText("Введите PIN администратора")
        enterPin(pin)
        rule.text("Войти").performClick()
        rule.waitText("Администратор")
    }

    @Test
    fun `PIN - создание, выход, неверный ввод и вход`() {
        rule.launch(w)
        rule.waitText("Режим администратора")
        rule.tap("Режим администратора")
        rule.waitText("Придумайте PIN администратора")
        enterPin("2468", "1357")
        rule.text("Сохранить и войти").performClick()
        rule.waitText("PIN-коды не совпадают.")
        rule.onAllNodes(hasSetTextAction())[0].performTextInput("2468")
        rule.onAllNodes(hasSetTextAction())[1].performTextClearance()
        rule.onAllNodes(hasSetTextAction())[1].performTextInput("2468")
        rule.text("Сохранить и войти").performClick()
        rule.waitText("Компании на проверке")
        assertTrue(w.container.session.hasAdminPin)

        rule.onNodeWithContentDescription("Выйти из режима администратора").performClick()
        rule.waitText("Ищу подработку")
        rule.tap("Режим администратора")
        rule.waitText("Введите PIN администратора")
        enterPin("1111")
        rule.text("Войти").performClick()
        rule.waitText("Неверный PIN. Осталось попыток: 4.")
        enterPin("2468")
        rule.text("Войти").performClick()
        rule.waitText("Компании на проверке")
    }

    @Test
    fun `проверка и отклонение компаний`() {
        val good = w.employer(name = "ООО «Таврида»", verified = false)
        openAdmin()
        rule.waitText("ООО «Таврида»")
        rule.text("Подтвердить").performClick()
        rule.waitText("Компания подтверждена")
        assertTrue(w.app.users.require(good.id).verified)
        rule.waitGone("ООО «Таврида»")

        val bad = w.employer(name = "ИП Сомнительный", verified = false) // заявка приходит, пока экран открыт
        rule.waitText("ИП Сомнительный")
        rule.text("Отклонить").performClick()
        rule.waitText("Отклонить заявку?")
        rule.onNode(hasText("Отклонить") and isDialogButton()).performClick()
        rule.waitText("Заявка отклонена")
        assertTrue(w.app.users.require(bad.id).blocked)
        assertTrue(w.app.notices.forUser(bad.id).any { it.kind == NoticeKind.COMPANY_REJECTED })
    }

    @Test
    fun `выплаты - реестр CSV и отметка о выплате`() {
        val employer = w.employer()
        val worker = w.worker(name = "Анна Ковальчук")
        w.app.users.setPayoutBank(worker.id, "Сбербанк")
        val shift = w.shift(employer, w.draft(startsIn = 2, pay = 3200))
        val booking = w.app.bookings.book(worker.id, shift.id)
        w.clock.set(shift.startsAt.minusMinutes(5))
        w.app.attendance.checkInByCode(worker.id, booking.id, shift.checkinCode)
        w.clock.set(shift.endsAt)
        w.app.attendance.checkOut(worker.id, booking.id)
        w.app.attendance.confirm(employer.id, booking.id)

        openAdmin()
        rule.text("Выплаты").performClick()
        rule.waitText("Анна Ковальчук")
        rule.waitText("Сбербанк", substring = true)

        rule.text("Выгрузить реестр CSV").performClick()
        rule.waitFor("окно «Поделиться» с CSV") { shadowOf(rule.activity).peekNextStartedActivity() != null }
        val chooser = shadowOf(rule.activity).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val files = File(rule.activity.cacheDir, "exports").listFiles().orEmpty()
        val csv = files.single().readText()
        assertTrue(csv.startsWith("\uFEFF"), "BOM для Excel")
        assertTrue("Анна Ковальчук" in csv && "3200" in csv)

        rule.text("Отметить выплаченной").performClick()
        rule.text("Да, выплачено").performClick()
        rule.waitText("Выплата отмечена")
        assertEquals(PayoutStatus.PAID, assertNotNull(w.app.payouts.forBooking(booking.id)).status)
        assertTrue(w.app.notices.forUser(worker.id).any { it.kind == NoticeKind.PAID })
    }

    @Test
    fun `поиск людей и блокировка`() {
        val worker = w.worker(name = "Пётр Сидоров")
        w.worker(name = "Мария Литвин")
        openAdmin()
        rule.text("Люди").performClick()
        rule.waitText("Мария Литвин")
        rule.onNode(hasSetTextAction()).performTextInput("сидор")
        rule.waitGone("Мария Литвин")
        rule.text("Заблокировать").performClick()
        rule.onNode(hasText("Заблокировать") and isDialogButton()).performClick()
        rule.waitText("Аккаунт заблокирован")
        assertTrue(w.app.users.require(worker.id).blocked)
        rule.waitText("Разблокировать")
        rule.text("Разблокировать").performClick()
        rule.onNode(hasText("Разблокировать") and isDialogButton()).performClick()
        rule.waitText("Аккаунт разблокирован")
        assertFalse(w.app.users.require(worker.id).blocked)
    }

    @Test
    fun `статистика сервиса`() {
        w.worker()
        w.employer(verified = false)
        openAdmin()
        rule.text("Статистика").performClick()
        rule.waitText("Исполнителей")
        rule.waitText("Выход на смены", substring = true)
        assertEquals(1, rule.onAllNodesWithText("На проверке").fetchSemanticsNodes().size)
    }
}
