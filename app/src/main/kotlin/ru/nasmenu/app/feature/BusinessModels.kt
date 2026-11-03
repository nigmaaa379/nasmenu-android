package ru.nasmenu.app.feature

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import ru.nasmenu.core.domain.BusinessText
import ru.nasmenu.core.model.HireOffer
import ru.nasmenu.core.model.HireStatus
import ru.nasmenu.core.model.Tariff
import ru.nasmenu.core.model.TariffPreview
import ru.nasmenu.core.model.TariffsState
import ru.nasmenu.core.model.Team
import ru.nasmenu.core.model.TeamMember
import ru.nasmenu.core.model.WorkerLevel
import ru.nasmenu.core.model.WorkerTeam
import ru.nasmenu.core.net.SmenaApi
import ru.nasmenu.core.net.userMessage

/**
 * Тарифы компании: текущая подписка, сравнение и переход с предпросмотром списания с баланса.
 * @param onChanged после смены тарифа — обновить профиль (ставки в форме смены).
 */
class TariffsModel(private val api: SmenaApi, private val onChanged: suspend () -> Unit = {}) {
    var state: TariffsState? by mutableStateOf(null)
        private set
    var errorMessage: String? by mutableStateOf(null)
        private set
    var notice: Notice? by mutableStateOf(null)
    /** Тариф, на который компания переходит (лист подтверждения), и сколько спишется. */
    var pending: Tariff? by mutableStateOf(null)
        private set
    var preview: TariffPreview? by mutableStateOf(null)
        private set
    /** Точек на тарифе с оплатой за точку. */
    var points by mutableStateOf(1)
        private set

    suspend fun load() {
        errorMessage = null
        val loaded = attempt({ api.tariffs() }) { errorMessage = it.userMessage } ?: return
        state = loaded
        points = loaded.current.points.coerceAtLeast(1)
    }

    fun isCurrent(tariff: Tariff): Boolean = state?.current?.tariff == tariff.code

    /** Открыть подтверждение перехода: сервер считает доплату с зачётом остатка периода. */
    suspend fun choose(tariff: Tariff) {
        val count = if (tariff.perPoint) points.coerceIn(1, tariff.maxPoints) else 1
        val result = attempt({ api.previewTariff(tariff.code, count) }) { notice = Notice.error(it) } ?: return
        pending = tariff
        preview = result
    }

    suspend fun changePoints(value: Int) {
        val tariff = pending ?: return
        points = value.coerceIn(1, tariff.maxPoints)
        preview = attempt({ api.previewTariff(tariff.code, points) }) { notice = Notice.error(it) } ?: preview
    }

    fun dismiss() {
        pending = null
        preview = null
    }

    /** Автопродление с карты компании; без карты сервер отвечает 409 с подсказкой привязать её в кошельке. */
    suspend fun setAutopay(enabled: Boolean): Boolean {
        val result = attempt({ api.setAutopay(enabled) }) { notice = Notice.error(it) } ?: return false
        state = result
        notice = Notice(BusinessText.autopayChanged(result.autopay))
        return true
    }

    /** Перейти на выбранный тариф. `true` — подключён (лист можно закрыть). */
    suspend fun confirm(): Boolean {
        val tariff = pending ?: return false
        val count = if (tariff.perPoint) points else 1
        val result = attempt({ api.changeTariff(tariff.code, count) }) { notice = Notice.error(it) } ?: return false
        state = result
        dismiss()
        notice = Notice(BusinessText.changed(result))
        onChanged()
        return true
    }
}

/** Своя команда компании: код приглашения, состав, перевод в штат. */
class TeamModel(private val api: SmenaApi, private val onChanged: suspend () -> Unit = {}) {
    var team: Team? by mutableStateOf(null)
        private set
    var errorMessage: String? by mutableStateOf(null)
        private set
    var notice: Notice? by mutableStateOf(null)
    /** Исполнитель, над которым идёт действие. */
    var busyId: Long? by mutableStateOf(null)
        private set

    suspend fun load() {
        errorMessage = null
        team = attempt({ api.team() }) { errorMessage = it.userMessage } ?: return
    }

    suspend fun regenerateCode() {
        team = attempt({ api.regenerateTeamCode() }) { notice = Notice.error(it) } ?: return
        notice = Notice("Новый код: ${team?.code}. Старый больше не работает.")
    }

    private suspend fun busy(member: TeamMember, block: suspend () -> Unit) {
        if (busyId != null) return
        busyId = member.worker.id
        try {
            block()
        } finally {
            busyId = null
        }
    }

    suspend fun remove(member: TeamMember) = busy(member) {
        team = attempt({ api.removeTeamMember(member.worker.id) }) { notice = Notice.error(it) } ?: return@busy
        notice = Notice("${member.worker.name} больше не в команде. Новые смены — по ставке новой пары.", Notice.Style.INFO)
    }

    /** Предложить перейти в штат. `true` — предложение отправлено. */
    suspend fun offerHire(member: TeamMember, message: String): Boolean {
        var sent = false
        busy(member) {
            val offer = attempt({ api.offerHire(member.worker.id, message.trim()) }) { notice = Notice.error(it) } ?: return@busy
            sent = true
            notice = Notice(if (offer.fee > 0) "Предложение отправлено. С баланса списано ${ru.nasmenu.core.domain.Format.money(offer.fee)} — " +
                "вернём, если исполнитель откажется." else "Предложение отправлено исполнителю.")
            load()
            onChanged()
        }
        return sent
    }

    suspend fun cancelOffer(member: TeamMember) = busy(member) {
        val offer = member.offer ?: return@busy
        attempt({ api.cancelHireOffer(offer.id) }) { notice = Notice.error(it) } ?: return@busy
        notice = Notice("Предложение отозвано" + if (offer.fee > 0) ", плата вернулась на баланс." else ".", Notice.Style.INFO)
        load()
        onChanged()
    }
}

/** Исполнитель: уровень, команды компаний, предложения перейти в штат. */
class WorkerTeamsModel(private val api: SmenaApi, private val onChanged: suspend () -> Unit = {}) {
    var level: WorkerLevel? by mutableStateOf(null)
        private set
    val teams = mutableStateListOf<WorkerTeam>()
    val offers = mutableStateListOf<HireOffer>()
    var loaded by mutableStateOf(false)
        private set
    var errorMessage: String? by mutableStateOf(null)
        private set
    var notice: Notice? by mutableStateOf(null)
    var code by mutableStateOf("")
    var codeIssue: String? by mutableStateOf(null)
        private set
    var busyId: Long? by mutableStateOf(null)
        private set

    val pendingOffers: List<HireOffer> get() = offers.filter { it.status == HireStatus.PENDING }

    suspend fun load() {
        errorMessage = null
        val result = attempt({
            coroutineScope {
                val level = async { api.myLevel() }
                val teams = async { api.myTeams() }
                val offers = async { api.hireOffers() }
                Triple(level.await(), teams.await(), offers.await())
            }
        }) { errorMessage = it.userMessage } ?: return
        level = result.first
        teams.clear()
        teams.addAll(result.second)
        offers.clear()
        offers.addAll(result.third)
        loaded = true
    }

    /** Вступить в команду по коду. `true` — вступили. */
    suspend fun join(): Boolean {
        val value = code.trim()
        if (value.length < 4) {
            codeIssue = "Введите код команды — его даёт компания."
            return false
        }
        codeIssue = null
        val result = attempt({ api.joinTeam(value) }) { codeIssue = it.userMessage } ?: return false
        teams.clear()
        teams.addAll(result.teams)
        code = ""
        notice = Notice("Вы в команде «${result.employer.name}».")
        return true
    }

    suspend fun leave(team: WorkerTeam) {
        if (busyId != null) return
        busyId = team.employer.id
        try {
            val result = attempt({ api.leaveTeam(team.employer.id) }) { notice = Notice.error(it) } ?: return
            teams.clear()
            teams.addAll(result)
            notice = Notice("Вы вышли из команды «${team.employer.name}».", Notice.Style.INFO)
        } finally {
            busyId = null
        }
    }

    suspend fun decide(offer: HireOffer, accept: Boolean) {
        val result = attempt({ api.decideHireOffer(offer.id, accept) }) { notice = Notice.error(it) } ?: return
        val index = offers.indexOfFirst { it.id == offer.id }
        if (index >= 0) offers[index] = result
        notice = if (accept) Notice("Вы приняли предложение «${BusinessText.offerFrom(result)}». Компания свяжется с вами.")
        else Notice("Вы отказались. Компания увидит ответ.", Notice.Style.INFO)
        if (accept) load()
        onChanged()
    }
}
