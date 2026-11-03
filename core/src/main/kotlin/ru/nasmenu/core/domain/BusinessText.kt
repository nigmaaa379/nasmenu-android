package ru.nasmenu.core.domain

import ru.nasmenu.core.model.Autopay
import ru.nasmenu.core.model.HireOffer
import ru.nasmenu.core.model.HireStatus
import ru.nasmenu.core.model.LevelCode
import ru.nasmenu.core.model.MemberStatus
import ru.nasmenu.core.model.Payout
import ru.nasmenu.core.model.Shift
import ru.nasmenu.core.model.Subscription
import ru.nasmenu.core.model.Tariff
import ru.nasmenu.core.model.TariffsState
import ru.nasmenu.core.model.TeamMember
import ru.nasmenu.core.model.TeamSource

/** Тексты бизнес-модели: тарифы, своя команда, перевод в штат, уровни — одинаковые в приложении и тестах. */
object BusinessText {
    const val TEAM_WHY = "Своя команда — исполнители, которые уже работали у вас или пришли по вашему коду. " +
        "Их смены идут по сниженной комиссии, а смену можно показать только им."
    const val CONTACTS_HIDDEN = "Телефон откроется после первой смены, в своей команде или за 2 часа до начала."
    const val WORKER_TEAMS_WHY = "Вступите в команду по коду компании — она сможет звать вас на смены напрямую, " +
        "а вы первыми увидите её смены."
    const val HIRE_WHY = "Перевод в штат: компания предлагает трудовой договор. Самозанятым брать смены у бывшего " +
        "работодателя нельзя два года после увольнения (422-ФЗ)."

    fun percent(value: Double): String = Format.decimal(value) + "%"

    fun source(source: TeamSource): String = when (source) {
        TeamSource.INVITE -> "Пришёл по вашему коду"
        TeamSource.PLATFORM -> "Нашли друг друга в сервисе"
        TeamSource.AUTO -> "После первых смен у вас"
    }

    fun workerSource(source: TeamSource): String = when (source) {
        TeamSource.INVITE -> "Вступили по коду"
        TeamSource.PLATFORM -> "Вступили по коду после смен"
        TeamSource.AUTO -> "После первых смен"
    }

    fun level(code: LevelCode?): Pair<String, StatusTone>? = when (code) {
        LevelCode.RELIABLE -> "Надёжный" to StatusTone.POSITIVE
        LevelCode.REGULAR -> "Опытный" to StatusTone.ACCENT
        LevelCode.NEW -> "Новичок" to StatusTone.NEUTRAL
        null -> null
    }

    fun hireStatus(status: HireStatus): Pair<String, StatusTone> = when (status) {
        HireStatus.PENDING -> "Ждёт ответа" to StatusTone.ACCENT
        HireStatus.ACCEPTED -> "Принято" to StatusTone.POSITIVE
        HireStatus.DECLINED -> "Отказ" to StatusTone.NEGATIVE
        HireStatus.CANCELLED -> "Отозвано" to StatusTone.NEUTRAL
        HireStatus.EXPIRED -> "Истекло" to StatusTone.NEUTRAL
    }

    /** Метки смены в ленте и у владельца: только своей команде, срочно, гарантия, страховка. */
    fun badges(shift: Shift): List<Pair<String, StatusTone>> = buildList {
        if (shift.teamOnly) add("Для своей команды" to StatusTone.ACCENT)
        if (shift.urgent) add("Срочно" to StatusTone.NEGATIVE)
        if (shift.guarantee) add("Гарантия выхода" to StatusTone.POSITIVE)
        if (shift.insurance) add("Страховка" to StatusTone.NEUTRAL)
    }

    /** Цена тарифа: «0 ₽», «4 900 ₽ за точку», «14 900 ₽» — без НДС, как в оферте. */
    fun price(tariff: Tariff): String = when {
        tariff.isFree -> "0${Format.NBSP}₽"
        tariff.perPoint -> "${Format.money(tariff.monthly)} за точку"
        else -> Format.money(tariff.monthly)
    }

    /** Строки условий тарифа для карточки сравнения. */
    fun terms(tariff: Tariff, freeHireHours: Int): List<String> = buildList {
        add("Комиссия за новую пару — ${percent(tariff.newPct)}")
        add("Своя команда — ${percent(tariff.teamPct)}")
        add(if (tariff.guaranteeIncluded) "Гарантия выхода включена" else "Гарантия выхода +${percent(tariff.guaranteePct)}")
        add(if (tariff.hireFee == 0) "Перевод в штат бесплатно"
            else "Перевод в штат ${Format.money(tariff.hireFee)}, после $freeHireHours${Format.NBSP}ч — бесплатно")
        if (tariff.maxPoints > 1) add(if (tariff.perPoint) "До ${tariff.maxPoints} точек" else "До ${tariff.maxPoints} точек включено")
    }

    fun current(sub: Subscription): String = buildString {
        append("«${sub.title}»")
        if (sub.points > 1) append(", ${Format.count(sub.points, "точка", "точки", "точек")}")
        sub.until?.let { append(" до ${Format.dayMonth(it)}") }
    }

    /** Что произошло после смены тарифа — для уведомления. */
    fun changed(state: TariffsState): String {
        val sub = state.current
        val next = sub.nextTitle
        return when {
            next != null && sub.until != null -> "С ${Format.dayMonth(sub.until)} — тариф «$next». До этого действует «${sub.title}»."
            (state.charged ?: 0) > 0 -> "Тариф ${current(sub)} подключён. С баланса списано ${Format.money(state.charged ?: 0)}."
            else -> "Тариф «${sub.title}» подключён."
        }
    }

    /** Подсказка под переключателем автопродления. */
    fun autopayHint(autopay: Autopay): String {
        val card = autopay.card
        return if (autopay.enabled && card != null) {
            "В конце периода спишем с баланса, а если на нём не хватит — с карты ${card.title.ifBlank { "компании" }}. " +
                "Тариф не прервётся."
        } else {
            "Сейчас тариф продлевается только с баланса: не хватит денег — перейдёте на «Старт». " +
                "Включите, чтобы недостающее списывалось с карты компании из кошелька."
        }
    }

    /** Сообщение после переключения автопродления. */
    fun autopayChanged(autopay: Autopay): String {
        val card = autopay.card
        return if (autopay.enabled && card != null) "Автопродление включено: ${card.title.ifBlank { "карта компании" }}."
        else "Автопродление выключено: тариф продлевается только с баланса."
    }

    /** Ставка исполнителя у компании: команда или сколько смен до неё. */
    fun memberRate(member: TeamMember, team: Double?, new: Double?): String = when {
        member.status == MemberStatus.HIRED -> "В штате"
        member.teamRate -> "Ставка команды${team?.let { " ${percent(it)}" } ?: ""}"
        else -> "Новая пара${new?.let { " ${percent(it)}" } ?: ""}: ещё ${Format.count(member.newPairLeft, "смена", "смены", "смен")}"
    }

    fun hirePrice(member: TeamMember): String = if (member.hireFee == 0) "Бесплатно"
        else "${Format.money(member.hireFee)} с НДС · бесплатно через ${Format.decimal(member.freeHireHoursLeft)}${Format.NBSP}ч"

    fun offerFrom(offer: HireOffer): String = offer.employer?.name ?: "Компания"

    /** «Получить сейчас»: сколько удержат за мгновенную выплату. */
    fun instantLabel(payout: Payout, free: Boolean, pct: Double): String {
        val fee = Pricing.instantFee(payout.amount, free, pct)
        return if (fee == 0) "Получить сейчас · бесплатно" else "Получить сейчас · −${Format.money(fee)}"
    }
}
