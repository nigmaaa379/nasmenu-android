package ru.nasmenu.app

import android.app.Application
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.MutableStateFlow
import ru.nasmenu.app.platform.BackgroundScheduler
import ru.nasmenu.app.platform.Fix
import ru.nasmenu.app.platform.LocationResult
import ru.nasmenu.app.platform.LocationSource
import ru.nasmenu.app.ui.AppRoot
import ru.nasmenu.app.ui.DeepLink
import ru.nasmenu.app.ui.theme.NaSmenuTheme
import ru.nasmenu.core.FixedClock
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.User
import ru.nasmenu.core.reference.Category
import ru.nasmenu.core.reference.Regions
import ru.nasmenu.core.service.DemoSeeder
import ru.nasmenu.core.service.EmployerForm
import ru.nasmenu.core.service.ShiftDraft
import ru.nasmenu.core.service.WorkerForm
import java.time.LocalDateTime
import java.util.Random

/** Планировщик, который только запоминает задачи. */
class RecordingScheduler : BackgroundScheduler {
    val scheduled = linkedMapOf<String, LocalDateTime>()
    val cancelled = mutableListOf<String>()
    var periodic = 0

    override fun schedulePeriodic() {
        periodic++
    }

    override fun scheduleAt(key: String, at: LocalDateTime, now: LocalDateTime) {
        scheduled[key] = at
    }

    override fun cancel(key: String) {
        cancelled += key
        scheduled.remove(key)
    }
}

/** Геопозиция по заказу теста. */
class FakeLocation(var result: LocationResult = LocationResult.Timeout) : LocationSource {
    var calls = 0

    override suspend fun current(): LocationResult {
        calls++
        return result
    }

    fun at(lat: Double, lon: Double, mock: Boolean = false) {
        result = LocationResult.Success(Fix(lat, lon, 12f, mock))
    }
}

val START: LocalDateTime = LocalDateTime.of(2026, 7, 10, 10, 0)

/** Приложение на базе в памяти с управляемыми часами — как на телефоне, но детерминированно. */
class TestWorld(start: LocalDateTime = START) {
    val context: Application = ApplicationProvider.getApplicationContext()
    val clock = FixedClock(start)
    val scheduler = RecordingScheduler()
    val location = FakeLocation()
    val container = AppContainer(
        context, dbName = null, clock = clock, scheduler = scheduler, location = location,
        random = Random(42), refreshEveryMs = 60_000,
    )
    val app get() = container.app
    val deepLink = MutableStateFlow<DeepLink?>(null)
    private var seq = 0

    fun phone(): String = "+7978" + (1_000_000 + ++seq).toString().takeLast(7)

    fun worker(city: String = "Симферополь", name: String = "Иван Петров"): User =
        app.users.registerWorker(WorkerForm(name, "01.01.1995", phone(), city, DemoSeeder.demoInn12(500 + ++seq), consent = true))

    fun employer(city: String = "Симферополь", name: String = "ООО Ромашка", verified: Boolean = true): User {
        val user = app.users.registerEmployer(EmployerForm(name, "Ольга Иванова", phone(), city, DemoSeeder.demoInn10(700 + ++seq), consent = true))
        return if (verified) app.users.verifyEmployer(user.id) else user
    }

    fun draft(city: String = "Симферополь", startsIn: Long = 24, hours: Long = 8, pay: Int = 2500, slots: Int = 2, title: String = "Сборщик заказов"): ShiftDraft {
        val c = Regions.city(city)!!
        val start = clock.now().plusHours(startsIn)
        return ShiftDraft(title, Category.WAREHOUSE, city, "ул. Киевская, 1", c.lat, c.lon, start, start.plusHours(hours), pay, slots, "Сборка заказов по листу")
    }

    fun shift(employer: User, draft: ShiftDraft = draft(employer.city)): Shift = app.shifts.create(employer.id, draft)

    fun login(user: User?) = container.session.switchTo(user?.id)
}

/** Показывает приложение целиком, как MainActivity. */
fun ComposeContentTestRule.launch(world: TestWorld, dark: Boolean = false) {
    setContent { NaSmenuTheme(dark = dark) { AppRoot(world.container, world.deepLink) } }
}

fun ComposeTestRule.waitText(text: String, substring: Boolean = false, timeoutMs: Long = 10_000) {
    try {
        waitUntil(timeoutMs) { onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
        throw AssertionError("Не дождались текста «$text». Экран:\n" + dump(), e)
    }
}

/** Дерево семантики всех окон — чтобы по падению теста было видно, что на экране. */
fun ComposeTestRule.dump(): String = onAllNodes(androidx.compose.ui.test.isRoot()).let { roots ->
    roots.fetchSemanticsNodes().indices.joinToString("\n---\n") { roots[it].printToString(maxDepth = 30) }
}

/** Ожидание произвольного условия с дампом экрана при неудаче. */
fun ComposeTestRule.waitFor(what: String, timeoutMs: Long = 10_000, condition: () -> Boolean) {
    try {
        waitUntil(timeoutMs, condition)
    } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
        throw AssertionError("Не дождались: $what. Экран:\n" + dump(), e)
    }
}

/** Ждёт элемент с описанием для озвучки (иконки, кнопки без видимой подписи в семантике). */
fun ComposeTestRule.waitDesc(description: String, timeoutMs: Long = 10_000) =
    waitFor("элемент «$description»", timeoutMs) {
        onAllNodes(androidx.compose.ui.test.hasContentDescription(description)).fetchSemanticsNodes().isNotEmpty()
    }

fun ComposeTestRule.waitGone(text: String, substring: Boolean = false, timeoutMs: Long = 10_000) {
    waitUntil(timeoutMs) { onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isEmpty() }
}

/** Поле ввода по подписи. */
fun ComposeTestRule.field(label: String): SemanticsNodeInteraction = onNode(hasSetTextAction() and hasText(label))

fun ComposeTestRule.type(label: String, value: String) {
    field(label).performScrollTo().performTextInput(value)
}

fun ComposeTestRule.text(text: String, substring: Boolean = false): SemanticsNodeInteraction =
    onNodeWithText(text, substring = substring)

/** Прокрутка ленивого списка до элемента с текстом. */
fun ComposeTestRule.scrollListTo(text: String, substring: Boolean = false) {
    onNode(hasScrollAction()).performScrollToNode(hasText(text, substring = substring))
}

/**
 * Ждёт текст, по пути прокручивая все списки экрана: элементы ленивых списков
 * за пределами экрана не существуют, пока до них не долистали.
 */
fun ComposeTestRule.reveal(text: String, substring: Boolean = false, timeoutMs: Long = 10_000) {
    val deadline = System.currentTimeMillis() + timeoutMs
    fun found() = onAllNodesWithText(text, substring = substring).fetchSemanticsNodes().isNotEmpty()
    while (true) {
        waitForIdle()
        if (found()) break
        val lists = onAllNodes(hasScrollAction())
        for (i in lists.fetchSemanticsNodes().indices) {
            runCatching { lists[i].performScrollToNode(hasText(text, substring = substring)) }
            if (found()) break
        }
        if (found()) break
        if (System.currentTimeMillis() > deadline) throw AssertionError("Не нашли «$text» даже с прокруткой. Экран:\n" + dump())
        mainClock.advanceTimeBy(200)
    }
    runCatching { onAllNodesWithText(text, substring = substring)[0].performScrollTo() }
}

/** Нажатие по тексту: при необходимости сначала прокручиваем к элементу. */
fun ComposeTestRule.tap(text: String, substring: Boolean = false) {
    val node = onNodeWithText(text, substring = substring)
    runCatching { node.performScrollTo() }
    node.performClick()
}
