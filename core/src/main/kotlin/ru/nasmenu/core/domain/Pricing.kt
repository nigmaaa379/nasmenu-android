package ru.nasmenu.core.domain

import ru.nasmenu.core.model.PriceBreakdown
import ru.nasmenu.core.model.PricingInfo
import ru.nasmenu.core.model.ShiftDraft
import ru.nasmenu.core.model.Subscription
import ru.nasmenu.core.model.Tariff
import kotlin.math.ceil

/**
 * Цена смены — те же формулы, что `services/pricing.py` сервера: предпросмотр в форме без запроса.
 * Резерв — по ставке «новая пара» (смена «только своей команде» — сразу по ставке команды),
 * опции — за каждое место, НДС — сверху на услуги сервиса. Окончательную сумму считает сервер при оплате.
 */
object Pricing {
    /** Тарифы по умолчанию — если сервер не прислал каталог (демо, старый сервер). */
    val defaultTariffs: List<Tariff> = listOf(
        Tariff("start", "Старт", 0, 0, false, 1, 15.0, 6.0, 5.0, false, 15_000, "Разовые смены"),
        Tariff("business", "Бизнес", 4_900, 5_978, true, 20, 12.0, 3.0, 3.0, false, 10_000, "От ~55 смен в месяц"),
        Tariff("network", "Сеть", 14_900, 18_178, false, 5, 10.0, 2.0, 0.0, true, 0, "Сети и склады, до 5 точек"),
    )

    val defaultInfo: PricingInfo = PricingInfo(mode = "tariffs", vatPct = 22.0, tariffs = defaultTariffs,
        payoutDelayH = 24, earlyAccessMin = 15)

    /** Процент от суммы в рублях с округлением вверх, как на сервере. */
    fun pct(amount: Int, percent: Double): Int = if (amount > 0 && percent > 0) ceil(amount * percent / 100.0 - 1e-9).toInt() else 0

    fun withVat(amount: Int, vatPct: Double): Int = amount + pct(amount, vatPct)

    /** Ставки компании: из подписки профиля или тарифа из каталога. */
    data class Rates(val newPct: Double, val teamPct: Double, val guaranteePct: Double, val vatPct: Double,
                     val urgentFee: Int = 199, val insuranceFee: Int = 29, val guaranteeIncluded: Boolean = false)

    fun rates(info: PricingInfo, subscription: Subscription?): Rates {
        val tariff = info.tariff(subscription?.tariff) ?: defaultTariffs.first()
        val guaranteeIncluded = subscription?.guaranteeIncluded ?: tariff.guaranteeIncluded
        return Rates(
            newPct = subscription?.newPct ?: tariff.newPct,
            teamPct = subscription?.teamPct ?: tariff.teamPct,
            guaranteePct = if (guaranteeIncluded) 0.0 else subscription?.guaranteePct ?: tariff.guaranteePct,
            vatPct = info.vatPct,
            urgentFee = info.extras.urgentFee,
            insuranceFee = info.extras.insuranceFee,
            guaranteeIncluded = guaranteeIncluded,
        )
    }

    /** Одна комиссия (PRICING=flat): без НДС сверху и платных опций. */
    fun flat(feePct: Int): Rates = Rates(feePct.toDouble(), feePct.toDouble(), 0.0, 0.0, 0, 0)

    fun quote(pay: Int, slots: Int, guarantee: Boolean, urgent: Boolean, insurance: Boolean, teamOnly: Boolean,
              rates: Rates): PriceBreakdown {
        val amount = pay.coerceAtLeast(0) * slots.coerceAtLeast(0)
        val commissionPct = if (teamOnly) rates.teamPct else rates.newPct
        val commission = pct(amount, commissionPct)
        val guaranteeFee = if (guarantee || rates.guaranteeIncluded) pct(amount, rates.guaranteePct) else 0
        val urgentFee = if (urgent) rates.urgentFee else 0
        val insuranceFee = if (insurance) rates.insuranceFee * slots else 0
        val net = commission + guaranteeFee + urgentFee + insuranceFee
        val vat = pct(net, rates.vatPct)
        return PriceBreakdown(amount, commission, commissionPct, guaranteeFee, urgentFee, insuranceFee, vat,
            net + vat, amount + net + vat, teamOnly)
    }

    fun quote(draft: ShiftDraft, rates: Rates): PriceBreakdown =
        quote(draft.pay, draft.slots, draft.guarantee, draft.urgent, draft.insurance, draft.audience == "team", rates)

    /** Доплата при смене платного тарифа: новый период минус неиспользованный остаток текущего (без НДС). */
    fun switchCharge(current: Tariff, currentPoints: Int, remainingDays: Double, new: Tariff, newPoints: Int, periodDays: Int = 30): Int {
        val credit = kotlin.math.floor(current.price(currentPoints) * remainingDays.coerceIn(0.0, periodDays.toDouble()) / periodDays).toInt()
        return (new.price(newPoints) - credit).coerceAtLeast(0)
    }

    /** Плата за перевод в штат: после [freeHours] часов совместной работы — бесплатно. */
    fun hireFee(tariff: Tariff, hours: Double, freeHours: Int = 300): Int = if (hours >= freeHours) 0 else tariff.hireFee

    /** Мгновенная выплата: 1 % от суммы, «Надёжным» — бесплатно. */
    fun instantFee(amount: Int, free: Boolean, pct: Double = 1.0): Int = if (free) 0 else pct(amount, pct)
}
