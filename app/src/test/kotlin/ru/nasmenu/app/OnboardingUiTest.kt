package ru.nasmenu.app

import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.nasmenu.core.model.Role
import ru.nasmenu.core.service.DemoSeeder
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Фича 10: знакомство, регистрация исполнителя и компании, демо-режим, аккаунты устройства. */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, qualifiers = "w411dp-h891dp")
class OnboardingUiTest {
    @get:Rule
    val rule = createComposeRule()

    private fun pickCity(name: String) {
        rule.onNodeWithContentDescription("Город").performScrollTo().performClick()
        rule.waitText("Ваш город")
        rule.text(name).performClick()
    }

    @Test
    fun `регистрация исполнителя с проверкой полей`() {
        val w = TestWorld()
        rule.launch(w)
        rule.waitText("Ищу подработку")
        rule.text("Ищу подработку").performClick()
        rule.waitText("Регистрация исполнителя")

        rule.type("ФИО", "Иван Петров")
        rule.type("Дата рождения", "01011995")
        rule.field("Дата рождения").assert(androidx.compose.ui.test.hasText("01.01.1995"))
        rule.type("Телефон", "+7 978 123-45-67")
        pickCity("Севастополь")
        rule.type("ИНН самозанятого", "123")
        rule.text("Зарегистрироваться").performScrollTo().performClick()
        rule.waitText("ИНН самозанятого состоит из 12 цифр.")

        rule.field("ИНН самозанятого").performTextClearance()
        rule.field("ИНН самозанятого").performTextInput(DemoSeeder.demoInn12(77))
        rule.text("Зарегистрироваться").performScrollTo().performClick()
        rule.waitText("Нужно согласие на обработку персональных данных.")

        rule.onNodeWithContentDescription("Согласие на обработку персональных данных").performScrollTo().performClick()
        rule.text("Зарегистрироваться").performScrollTo().performClick()
        rule.waitText("Смены рядом")

        val user = w.app.users.accounts().single()
        assertEquals(Role.WORKER, user.role)
        assertEquals("+79781234567", user.phone)
        assertEquals("Севастополь", user.city)
        assertEquals(user.id, w.container.session.activeUserId.value)
    }

    @Test
    fun `регистрация компании - на проверке до решения администратора`() {
        val w = TestWorld()
        rule.launch(w)
        rule.waitText("Я работодатель")
        rule.text("Я работодатель").performClick()
        rule.type("Название компании", "ООО «Таврида»")
        rule.type("Контактное лицо", "Ольга Иванова")
        rule.type("Телефон", "89781112233")
        pickCity("Симферополь")
        rule.type("ИНН", DemoSeeder.demoInn10(5))
        rule.onNodeWithContentDescription("Согласие на обработку персональных данных").performScrollTo().performClick()
        rule.text("Отправить на проверку").performScrollTo().performClick()

        rule.waitText("Компания на проверке")
        rule.waitText("Смены компании")
        assertTrue(
            rule.onAllNodes(androidx.compose.ui.test.hasContentDescription("Новая смена")).fetchSemanticsNodes().isEmpty(),
            "Публикация закрыта до проверки",
        )
        val user = w.app.users.accounts().single()
        assertEquals(Role.EMPLOYER, user.role)
        assertFalse(user.verified)
    }

    @Test
    fun `демо-режим открывает аккаунт с примерами смен`() {
        val w = TestWorld()
        rule.launch(w)
        rule.waitText("Посмотреть на демо-данных")
        rule.text("Посмотреть на демо-данных").performScrollTo().performClick()
        rule.waitText("Смены рядом")
        rule.waitText("Открыто:", substring = true)
        val active = w.app.users.require(w.container.session.activeUserId.value!!)
        assertTrue(active.demo && active.isWorker)
        assertTrue(w.app.demo.isSeeded())
    }

    @Test
    fun `аккаунты устройства - добавить и вернуться`() {
        val w = TestWorld()
        val worker = w.worker(name = "Анна Ковальчук")
        w.login(worker)
        rule.launch(w)
        rule.waitText("Смены рядом")
        rule.text("Профиль").performClick()
        rule.reveal("Добавить аккаунт")
        rule.text("Добавить аккаунт").performClick()
        rule.waitText("Я работодатель")
        rule.text("Анна Ковальчук").performScrollTo().performClick()
        rule.waitText("Смены рядом")
        assertEquals(worker.id, w.container.session.activeUserId.value)
    }
}

fun androidx.compose.ui.test.junit4.ComposeTestRule.onAllNodesWithTextCount(text: String): Int =
    onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size
