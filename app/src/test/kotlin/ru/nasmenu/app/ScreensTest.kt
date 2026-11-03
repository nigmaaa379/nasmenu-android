package ru.nasmenu.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.nasmenu.app.env.AppEnvironment
import ru.nasmenu.app.feature.AppModel
import ru.nasmenu.app.feature.PushToken
import ru.nasmenu.app.ui.design.LocalStaticMaps
import ru.nasmenu.app.ui.screens.AppRoot
import ru.nasmenu.app.ui.theme.SmenaTheme
import ru.nasmenu.core.demo.DemoApi
import ru.nasmenu.core.domain.MoscowTime
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.model.ShiftDraft
import ru.nasmenu.core.model.WorkerRegistration
import ru.nasmenu.core.net.MemoryTokenStore

/**
 * Экраны приложения на демо-данных: проверка навигации и снимки для сравнения с iOS
 * (папка `app/build/outputs/roborazzi`).
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h852dp-xxhdpi")
@OptIn(ExperimentalTestApi::class)
class ScreensTest {
    @get:Rule
    val compose = createComposeRule()

    /** Вторник 2 июня 2026, 09:30 по Москве — как в iOS-снимках. */
    private val now = MoscowTime.date(2026, 6, 2, 9, 30)

    private fun app(signedIn: Boolean = true): AppModel {
        val demo = { role: Role? -> DemoApi(clock = { now }, registeredAs = role, signedIn = true) }
        return AppModel(DemoApi(clock = { now }, signedIn = signedIn), now = { now }, makeDemoApi = demo)
    }

    private fun show(app: AppModel) {
        val env = AppEnvironment(ApplicationProvider.getApplicationContext()) { MemoryTokenStore() }
        compose.setContent {
            SmenaTheme(dark = false) {
                CompositionLocalProvider(LocalStaticMaps provides true) { AppRoot(app, env) }
            }
        }
        compose.waitForIdle()
    }

    private fun snap(name: String) {
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("$name.png")
    }

    private fun tab(title: String) {
        compose.onAllNodesWithText(title).onFirst().performClick()
        compose.waitForIdle()
    }

    @Test
    fun login() {
        val app = app(signedIn = false)
        runBlocking { app.start() }
        show(app)
        compose.onNodeWithText("Войти через Telegram", ignoreCase = true).assertIsDisplayed()
        compose.onNodeWithText("Войти по почте", ignoreCase = true).assertIsDisplayed()
        snap("01_login")
        compose.onNodeWithText("Войти по почте", ignoreCase = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Получить код", ignoreCase = true).assertIsDisplayed()
        snap("01b_login_email")
    }

    @Test
    fun registration() {
        val app = app()
        runBlocking { app.enterDemo(null) }
        show(app)
        compose.onNodeWithText("Регистрация", ignoreCase = true).assertIsDisplayed()
        snap("02_registration")
        compose.onAllNodesWithText("Я компания", ignoreCase = true).onFirst().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Кто заключает договор", ignoreCase = true).onFirst().assertExists()
        snap("02b_registration_company")
    }

    /** Исполнитель без статуса самозанятого: смену не взять, в профиле — «Мой налог» и повторная проверка. */
    @Test
    fun taxRequired() {
        val demo = { _: Role? -> DemoApi(clock = { now }, signedIn = true).apply { npdRegistered = false } }
        val app = AppModel(DemoApi(clock = { now }, signedIn = true), now = { now }, makeDemoApi = demo)
        runBlocking {
            app.enterDemo(null)
            val me = app.api.registerWorker(WorkerRegistration(consent = true, fullName = "Анна Смирнова",
                birthDate = "2000-04-12", phone = "+79781234567", city = "Симферополь", inn = "500100732259"))
            app.didRegister(me)
            app.notice = null
        }
        show(app)
        compose.waitUntil(5_000) { compose.onAllNodes(hasClickAction() and hasText("₽", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasClickAction() and hasText("₽", substring = true)).onFirst().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Подтвердить статус в профиле", ignoreCase = true).assertExists()
        snap("17_tax_required")
        compose.onNodeWithText("Подтвердить статус в профиле", ignoreCase = true).performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Статус самозанятого", ignoreCase = true).onFirst().assertExists()
        snap("18_profile_tax")
    }

    @Test
    fun worker() {
        val app = app()
        runBlocking { app.enterDemo(Role.WORKER) }
        show(app)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Открыть подробности смены", substring = true).fetchSemanticsNodes().isNotEmpty() ||
            compose.onAllNodes(hasClickAction() and hasText("₽", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        snap("03_feed")

        compose.onAllNodes(hasClickAction() and hasText("₽", substring = true)).onFirst().performClick()
        compose.waitForIdle()
        snap("04_shift_detail")
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()

        tab("Мои смены")
        snap("05_my_shifts")
        tab("Кошелёк")
        compose.onAllNodesWithText("Куда выплачивать", ignoreCase = true).onFirst().assertExists()
        snap("06_wallet")
        tab("Профиль")
        compose.onAllNodesWithText("Все документы", ignoreCase = true).onFirst().assertExists()
        snap("07_profile")
        tab("Админ")
        snap("08_admin")
    }

    @Test
    fun employer() {
        val app = app()
        runBlocking { app.enterDemo(Role.EMPLOYER) }
        show(app)
        snap("09_employer_shifts")
        compose.onAllNodes(hasClickAction() and hasText("Сборщик", substring = true)).onFirst().performClick()
        compose.waitForIdle()
        snap("10_roster")
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()
        tab("Кошелёк")
        compose.onAllNodesWithText("Баланс компании", ignoreCase = true).onFirst().assertExists()
        snap("21_wallet_employer")
        tab("Мои смены")
        compose.onNodeWithText("Опубликовать смену", ignoreCase = true).performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        snap("11_shift_form")
    }

    @Test
    fun employerRequisites() {
        val app = app()
        runBlocking { app.enterDemo(Role.EMPLOYER) }
        show(app)
        tab("Профиль")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Изменить реквизиты", ignoreCase = true))
        snap("19_profile_requisites")
        compose.onNodeWithText("Изменить реквизиты", ignoreCase = true).performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        snap("20_requisites_sheet")
    }

    /** Безопасная сделка: оплата новой смены, спор по записи, споры у администратора. */
    @Test
    fun escrow() {
        val app = app()
        runBlocking { app.enterDemo(Role.EMPLOYER) }
        val start = MoscowTime.date(2026, 6, 4, 9, 0)
        runBlocking {
            app.api.createShift(ShiftDraft(
                title = "Фасовщик на склад", category = "warehouse", city = "Симферополь", address = "ул. Ленина, 1",
                lat = 44.95, lon = 34.1, startsAt = start, endsAt = start.plusSeconds(8 * 3600L), pay = 2400, slots = 2,
            ))
        }
        show(app)
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Фасовщик", substring = true))
        compose.onAllNodes(hasClickAction() and hasText("Фасовщик", substring = true)).onFirst().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Не оплачена", substring = true, ignoreCase = true).onFirst().assertExists()
        snap("12_funding")
        compose.onNode(hasScrollAction()).performScrollToNode(hasClickAction() and hasText("Оплатить", substring = true, ignoreCase = true))
        compose.onNode(hasClickAction() and hasText("Оплатить", substring = true, ignoreCase = true)).performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Оплачена", substring = true, ignoreCase = true).onFirst().assertExists()
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.waitForIdle()

        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Сборщик", substring = true))
        compose.onAllNodes(hasClickAction() and hasText("Сборщик", substring = true)).onFirst().performClick()
        compose.waitForIdle()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Открыть спор", ignoreCase = true))
        snap("13_roster_escrow")
        compose.onAllNodesWithText("Открыть спор", ignoreCase = true).onFirst().performClick()
        compose.waitForIdle()
        snap("14_dispute_sheet")
    }

    /** Документы: принятие оферты при входе, раздел в профиле, акт на подпись. */
    @Test
    fun documents() {
        val demo = { role: Role? -> DemoApi(clock = { now }, registeredAs = role, signedIn = true, offerAccepted = false) }
        val app = AppModel(DemoApi(clock = { now }, signedIn = true), now = { now }, makeDemoApi = demo)
        runBlocking { app.enterDemo(Role.WORKER) }
        show(app)
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Принимаю условия", ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
        snap("22_offer_sheet")
        compose.onNodeWithText("Принимаю условия", ignoreCase = true).performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Принимаю условия", ignoreCase = true).fetchSemanticsNodes().isEmpty() }
        tab("Профиль")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Все документы", ignoreCase = true))
        snap("23_profile_documents")
        compose.onNodeWithText("Все документы", ignoreCase = true).performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Подпишите", ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
        snap("24_documents")
        compose.onAllNodes(hasClickAction() and hasText("Акт об оказании услуг", substring = true)).onFirst().performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onAllNodesWithText("Подписать", ignoreCase = true).onFirst().assertExists()
        snap("25_document_sheet")
    }

    /** Поддержка: карточка в профиле, список с ответом, переписка, новое обращение; токен пушей уходит на сервер. */
    @Test
    fun support() {
        var demoApi: DemoApi? = null
        val demo = { role: Role? -> DemoApi(clock = { now }, registeredAs = role, signedIn = true).also { demoApi = it } }
        val app = AppModel(DemoApi(clock = { now }, signedIn = true), now = { now }, makeDemoApi = demo, push = { PushToken("fcm-test-token") })
        runBlocking { app.enterDemo(Role.WORKER) }
        show(app)
        compose.waitUntil(5_000) { demoApi?.devices?.contains("fcm-test-token") == true }
        assertEquals("fcm-test-token", app.pushToken?.value)
        tab("Профиль")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Открыть обращения", ignoreCase = true))
        snap("26_profile_support")
        compose.onNodeWithText("Открыть обращения", ignoreCase = true).performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Новый ответ", ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
        snap("27_support_list")
        compose.onAllNodes(hasClickAction() and hasText("Когда придут деньги", substring = true)).onFirst().performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Выплата ушла", substring = true).fetchSemanticsNodes().isNotEmpty() }
        snap("28_support_ticket")
        compose.waitUntil(5_000) { app.me?.supportUnread == 0 }
        compose.onNode(hasScrollAction()).performScrollToNode(hasSetTextAction())
        compose.onNode(hasSetTextAction()).performTextInput("Спасибо, пришли!")
        compose.onNodeWithText("Отправить", ignoreCase = true).performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Спасибо, пришли!").fetchSemanticsNodes().isNotEmpty() }
        runBlocking { app.signOut() }
        assertTrue(demoApi?.devices?.isEmpty() == true)
    }

    @Test
    fun supportNewTicket() {
        val app = app()
        runBlocking { app.enterDemo(Role.EMPLOYER) }
        show(app)
        tab("Профиль")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Открыть обращения", ignoreCase = true))
        compose.onNodeWithText("Открыть обращения", ignoreCase = true).performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Новое обращение", ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Новое обращение", ignoreCase = true).performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNodeWithText("Документы").performClick()
        compose.onAllNodes(hasSetTextAction())[1].performTextInput("Не открывается счёт в PDF")
        snap("29_support_new")
        compose.onNodeWithText("Отправить", ignoreCase = true).performScrollTo().performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Обращение № 3").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("Не открывается счёт в PDF").onFirst().assertExists()
    }

    @Test
    fun adminSupport() {
        val app = app()
        runBlocking { app.enterDemo(Role.WORKER) }
        show(app)
        tab("Админ")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Обращения", ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Обращения", ignoreCase = true))
        compose.onAllNodes(hasClickAction() and hasText("Обращения", ignoreCase = true)).onFirst().performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Все", ignoreCase = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Все", ignoreCase = true).performClick()
        compose.waitForIdle()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Как сменить номер", substring = true).fetchSemanticsNodes().isNotEmpty() }
        snap("30_admin_support")
    }

    @Test
    fun adminDisputes() {
        val app = app()
        runBlocking { app.enterDemo(Role.WORKER) }
        show(app)
        tab("Админ")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Решить спор", ignoreCase = true))
        snap("15_admin_disputes")
        compose.onNodeWithText("Решить спор", ignoreCase = true).performClick()
        compose.waitForIdle()
        snap("16_resolve_sheet")
    }
}
