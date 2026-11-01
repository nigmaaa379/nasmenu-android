package ru.nasmenu.app

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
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
import ru.nasmenu.app.ui.design.LocalStaticMaps
import ru.nasmenu.app.ui.screens.AppRoot
import ru.nasmenu.app.ui.theme.SmenaTheme
import ru.nasmenu.core.demo.DemoApi
import ru.nasmenu.core.domain.MoscowTime
import ru.nasmenu.core.model.Role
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
        snap("01_login")
    }

    @Test
    fun registration() {
        val app = app()
        runBlocking { app.enterDemo(null) }
        show(app)
        compose.onNodeWithText("Регистрация", ignoreCase = true).assertIsDisplayed()
        snap("02_registration")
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
        tab("Заработок")
        snap("06_earnings")
        tab("Профиль")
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
        compose.onNodeWithText("Опубликовать смену", ignoreCase = true).performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        snap("11_shift_form")
    }
}
