package ru.nasmenu.app

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Снимки ключевых экранов (Roborazzi) в светлой и тёмной теме — для визуальной проверки
 * вёрстки без эмулятора. Файлы: app/build/outputs/roborazzi.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, qualifiers = "w393dp-h851dp-xhdpi")
class ScreenshotTest {
    @get:Rule
    val rule = createComposeRule()

    private val w = TestWorld()

    private fun demo(asWorker: Boolean = true, company: String? = null) {
        w.app.demo.seed()
        val accounts = w.app.users.accounts().filter { it.demo }
        val user = if (company != null) accounts.first { it.companyName == company } else accounts.first { it.isWorker == asWorker }
        w.login(user)
    }

    private fun shot(name: String) {
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("$name.png")
    }

    @Test
    fun welcome() {
        rule.launch(w)
        rule.waitText("Ищу подработку")
        shot("01_welcome")
    }

    @Test
    fun workerScreens() {
        demo()
        rule.launch(w)
        rule.waitText("Открыто:", substring = true)
        shot("02_worker_shifts")
        rule.text("Мои смены").performClick()
        rule.waitText("Предстоящие", substring = true)
        shot("03_worker_my_shifts")
        rule.text("Заработок").performClick()
        rule.waitText("К выплате", substring = true)
        shot("04_worker_earnings")
        rule.text("Профиль").performClick()
        rule.waitText("Исполнитель · самозанятый")
        shot("05_worker_profile")
    }

    @Test
    fun shiftDetail() {
        demo()
        rule.launch(w)
        rule.waitText("Открыто:", substring = true)
        val first = w.app.shifts.listOpen(w.app.users.require(w.container.session.activeUserId.value!!).city).first()
        rule.onAllNodesWithContentDescription("Смена ${first.title}")[0].performClick()
        rule.waitText("Записаться", substring = true)
        shot("06_shift_detail")
    }

    @Test
    fun employerScreens() {
        demo(company = "Склад «Таврида»")
        rule.launch(w)
        rule.waitText("Смены компании")
        shot("07_employer_shifts")
        rule.text("Подтвердить").performClick()
        rule.waitText("Ждут подтверждения")
        shot("08_employer_awaiting")
        rule.text("Состав смены").performClick()
        rule.waitText("Записано")
        shot("09_employer_shift")
    }

    @Test
    fun createShift() {
        demo(company = "Склад «Таврида»")
        rule.launch(w)
        rule.waitDesc("Новая смена")
        rule.onNode(androidx.compose.ui.test.hasContentDescription("Новая смена")).performClick()
        rule.waitText("Опубликовать смену")
        shot("10_create_shift")
    }

    @Test
    fun admin() {
        demo()
        w.employer(name = "ООО «Новый склад»", verified = false)
        w.container.session.setAdminPin("2468")
        rule.launch(w)
        rule.waitText("Компании на проверке")
        shot("11_admin_companies")
        rule.text("Выплаты").performClick()
        rule.waitText("Ожидают выплаты", substring = true)
        shot("12_admin_payouts")
        rule.text("Статистика").performClick()
        rule.waitText("Выход на смены", substring = true)
        shot("13_admin_stats")
    }

    @Test
    fun darkTheme() {
        demo()
        rule.launch(w, dark = true)
        rule.waitText("Открыто:", substring = true)
        shot("14_dark_shifts")
        rule.text("Заработок").performClick()
        rule.waitText("К выплате", substring = true)
        shot("15_dark_earnings")
    }

    @Test
    fun registration() {
        rule.launch(w)
        rule.waitText("Ищу подработку")
        rule.text("Ищу подработку").performClick()
        rule.waitText("Регистрация исполнителя")
        shot("16_register_worker")
    }
}
