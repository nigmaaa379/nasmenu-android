package ru.nasmenu.core

import ru.nasmenu.core.domain.Checked
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.MoscowTime
import ru.nasmenu.core.domain.SafeLinks
import ru.nasmenu.core.domain.ServerAddress
import ru.nasmenu.core.domain.Validation
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DomainTest {
    private val nb = Format.NBSP

    @Test fun money() {
        assertEquals("2${nb}500$nb₽", Format.money(2500))
        assertEquals("1${nb}234${nb}567$nb₽", Format.money(1_234_567))
        assertEquals("−300$nb₽", Format.money(-300))
    }

    @Test fun plural() {
        assertEquals("1${nb}смена", Format.count(1, "смена", "смены", "смен"))
        assertEquals("3${nb}смены", Format.count(3, "смена", "смены", "смен"))
        assertEquals("11${nb}смен", Format.count(11, "смена", "смены", "смен"))
        assertEquals("22${nb}смены", Format.count(22, "смена", "смены", "смен"))
    }

    @Test fun decimalAndRating() {
        assertEquals("8", Format.decimal(8.0))
        assertEquals("4,8", Format.decimal(4.75))
        assertEquals("Новый", Format.rating(null, 0))
        assertEquals("4,9 · 18${nb}оценок", Format.rating(4.9, 18))
    }

    @Test fun dates() {
        val now = MoscowTime.date(2025, 6, 2, 10)
        assertEquals("Сегодня", Format.day(MoscowTime.date(2025, 6, 2, 23, 59), now))
        assertEquals("Завтра", Format.day(MoscowTime.date(2025, 6, 3, 9), now))
        assertEquals("чт, 5${nb}июня", Format.day(MoscowTime.date(2025, 6, 5, 9), now))
        assertEquals("Завтра, 09:00–17:00", Format.shiftWhen(MoscowTime.date(2025, 6, 3, 9), MoscowTime.date(2025, 6, 3, 17), now))
        assertEquals("через 1${nb}ч 30${nb}мин", Format.countdown(now.plusSeconds(5400), now))
        assertEquals("+7 978 123-45-67", Format.phone("+79781234567"))
    }

    @Test fun validation() {
        assertTrue(Validation.isValidInn("7707083893"))
        assertTrue(Validation.isValidInn("500100732259"))
        assertFalse(Validation.isValidInn("500100732258"))
        assertEquals(Checked.Ok("+79781234567"), Validation.phone("8 (978) 123-45-67"))
        assertTrue(Validation.inn("7707083893", personOnly = true) is Checked.Bad)
        assertTrue(Validation.bankName("Карта 1234 5678") is Checked.Bad)
        assertEquals(Checked.Ok("Т-Банк"), Validation.bankName("  Т-Банк "))
    }

    @Test fun serverAddress() {
        assertEquals(Checked.Ok("https://api.nasmenu.ru"), ServerAddress.parse("api.nasmenu.ru/"))
        assertEquals(Checked.Ok("http://192.168.1.5:8080"), ServerAddress.parse("http://192.168.1.5:8080", allowPrivateNetwork = true))
        // В релизе HTTP в локальную сеть запрещён network_security_config — адрес не принимается заранее.
        assertTrue(ServerAddress.parse("http://192.168.1.5:8080") is Checked.Bad)
        assertEquals(Checked.Ok("http://10.0.2.2:8080"), ServerAddress.parse("http://10.0.2.2:8080"))
        assertEquals(Checked.Ok("http://smena.local:8080"), ServerAddress.parse("http://smena.local:8080"))
        assertTrue(ServerAddress.parse("http://example.com") is Checked.Bad)
        assertTrue(ServerAddress.parse("ftp://example.com") is Checked.Bad)
        assertTrue(ServerAddress.parse("nohost") is Checked.Bad)
    }

    @Test fun telegramLinks() {
        assertTrue(SafeLinks.isTelegramLink("tg://resolve?domain=nasmenu_bot&start=login_abc"))
        assertTrue(SafeLinks.isTelegramLink("https://t.me/nasmenu_bot?start=login_abc"))
        assertFalse(SafeLinks.isTelegramLink("https://t.me.evil.ru/nasmenu_bot"))
        assertFalse(SafeLinks.isTelegramLink("http://t.me/nasmenu_bot"))
        assertFalse(SafeLinks.isTelegramLink("https://user@t.me/nasmenu_bot"))
        assertFalse(SafeLinks.isTelegramLink("tg://msg_url?url=https://evil.ru"))
        assertFalse(SafeLinks.isTelegramLink("intent://scan/#Intent;scheme=zxing;end"))
        assertFalse(SafeLinks.isTelegramLink("javascript:alert(1)"))
        assertFalse(SafeLinks.isTelegramLink(""))
        assertFalse(SafeLinks.isTelegramLink(null))
    }

    @Test fun paymentLinks() {
        assertTrue(SafeLinks.isPaymentUrl("https://yoomoney.ru/checkout/payments/v2/contract?orderId=1"))
        assertTrue(SafeLinks.isPaymentUrl("https://checkout.yookassa.ru/pay/1"))
        assertFalse(SafeLinks.isPaymentUrl("http://yoomoney.ru/checkout"))
        assertFalse(SafeLinks.isPaymentUrl("https://yoomoney.ru.evil.com/checkout"))
        assertFalse(SafeLinks.isPaymentUrl("https://evilyoomoney.ru/checkout"))
        assertFalse(SafeLinks.isPaymentUrl("https://yoomoney.ru@evil.com/checkout"))
        assertFalse(SafeLinks.isPaymentUrl("file:///sdcard/pay.html"))
        assertFalse(SafeLinks.isPaymentUrl("https://pay.example.test/checkout/1"))
        assertTrue(SafeLinks.isPaymentUrl("https://pay.example.test/checkout/1", allowAnyHttpsHost = true))
        assertFalse(SafeLinks.isPaymentUrl("intent://pay#Intent;end", allowAnyHttpsHost = true))
        assertFalse(SafeLinks.isPaymentUrl(null))
    }
}
