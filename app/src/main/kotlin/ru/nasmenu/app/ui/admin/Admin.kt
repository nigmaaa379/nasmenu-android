package ru.nasmenu.app.ui.admin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import ru.nasmenu.app.AppContainer
import ru.nasmenu.app.platform.Intents
import ru.nasmenu.app.platform.Session
import ru.nasmenu.app.ui.BaseVm
import ru.nasmenu.app.ui.LocalContainer
import ru.nasmenu.app.ui.LocalSnackbar
import ru.nasmenu.app.ui.Messages
import ru.nasmenu.app.ui.Ui
import ru.nasmenu.app.ui.UiContent
import ru.nasmenu.app.ui.components.ConfirmDialog
import ru.nasmenu.app.ui.components.EmptyState
import ru.nasmenu.app.ui.components.HomeNavBar
import ru.nasmenu.app.ui.components.ListPadding
import ru.nasmenu.app.ui.components.NavItem
import ru.nasmenu.app.ui.components.Pill
import ru.nasmenu.app.ui.components.Receipt
import ru.nasmenu.app.ui.components.ReceiptDivider
import ru.nasmenu.app.ui.components.ReceiptLine
import ru.nasmenu.app.ui.components.ScreenScaffold
import ru.nasmenu.app.ui.components.SectionTitle
import ru.nasmenu.app.ui.components.highlighted
import ru.nasmenu.app.ui.components.label
import ru.nasmenu.app.ui.rememberVm
import ru.nasmenu.app.ui.theme.Mono
import ru.nasmenu.app.ui.theme.extraColors
import ru.nasmenu.core.Format
import ru.nasmenu.core.model.BookingStatus
import ru.nasmenu.core.model.PayoutView
import ru.nasmenu.core.model.User
import ru.nasmenu.core.service.PendingSummary
import ru.nasmenu.core.service.Stats
import java.time.format.DateTimeFormatter

// --- Вход по PIN -----------------------------------------------------------------------------

@Composable
fun AdminGate(onClose: () -> Unit) {
    val session = LocalContainer.current.session
    val creating = !session.hasAdminPin
    var pin by rememberSaveable { mutableStateOf("") }
    var repeat by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(onBack = onClose)
    val submit = {
        error = when {
            creating && pin != repeat -> "PIN-коды не совпадают."
            creating -> if (session.setAdminPin(pin) == Session.PinResult.Ok) null else "PIN — от 4 до 8 цифр."
            else -> when (val r = session.unlockAdmin(pin)) {
                Session.PinResult.Ok -> null
                is Session.PinResult.Wrong -> "Неверный PIN. Осталось попыток: ${r.attemptsLeft}."
                is Session.PinResult.Locked -> "Слишком много попыток. Подождите ${r.seconds} с."
                Session.PinResult.Invalid -> "PIN — от 4 до 8 цифр."
            }
        }
        if (error != null) pin = ""
    }
    ScreenScaffold(title = "Режим администратора", onBack = onClose) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            Text(
                if (creating) "Придумайте PIN администратора" else "Введите PIN администратора",
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                if (creating) "4–8 цифр. Он защищает проверку компаний, выплаты и блокировки на этом устройстве."
                else "После 5 неверных попыток вход блокируется на 30 секунд.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
            PinField("PIN", pin) { pin = it; error = null }
            if (creating) PinField("Повторите PIN", repeat) { repeat = it; error = null }
            if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(16.dp))
            Button(onClick = submit, enabled = pin.length >= 4, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(if (creating) "Сохранить и войти" else "Войти")
            }
        }
    }
}

@Composable
private fun PinField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() }.take(8)) },
        label = { Text(label) },
        singleLine = true,
        textStyle = Mono.amount,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

// --- Панель администратора -------------------------------------------------------------------

data class PayoutsState(val summary: PendingSummary, val list: List<PayoutView>)

class AdminVm(c: AppContainer) : BaseVm(c) {
    val query = MutableStateFlow("")
    val companies = observe { app.users.unverifiedEmployers() }
    val payouts = observe { PayoutsState(app.payouts.pendingSummary(), app.payouts.listPending()) }
    val people = observe(query) { q -> app.users.search(q) }
    val stats = observe { app.stats.overview() }

    fun verify(id: Long) = act(success = "Компания подтверждена") { app.users.verifyEmployer(id) }

    fun reject(id: Long) = act(success = "Заявка отклонена") { app.users.rejectEmployer(id) }

    fun markPaid(id: Long) = act(success = "Выплата отмечена") { app.payouts.markPaid(id) }

    fun setBlocked(id: Long, blocked: Boolean) =
        act(success = if (blocked) "Аккаунт заблокирован" else "Аккаунт разблокирован") { app.users.setBlocked(id, blocked) }

    fun exportCsv(onReady: (String, Int) -> Unit) = act(onSuccess = { (csv, n): Pair<String, Int> ->
        if (n == 0) say("Нет ожидающих выплат") else onReady(csv, n)
    }) { app.payouts.exportPendingCsv() }
}

@Composable
fun AdminHome(onExit: () -> Unit) {
    val vm = rememberVm(key = "admin") { AdminVm(it) }
    Messages(vm, LocalSnackbar.current)
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val companies by vm.companies.collectAsStateWithLifecycle()
    val payouts by vm.payouts.collectAsStateWithLifecycle()
    BackHandler(onBack = onExit)
    val items = listOf(
        NavItem("Компании", Icons.Outlined.Business, (companies as? Ui.Ready)?.value?.size ?: 0),
        NavItem("Выплаты", Icons.Outlined.Payments, (payouts as? Ui.Ready)?.value?.summary?.count ?: 0),
        NavItem("Люди", Icons.Outlined.Groups),
        NavItem("Статистика", Icons.Outlined.Insights),
    )
    ScreenScaffold(
        title = "Администратор",
        onBack = null,
        actions = {
            IconButton(onClick = onExit) { Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = "Выйти из режима администратора") }
        },
        bottomBar = { HomeNavBar(items, tab) { tab = it } },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                0 -> CompaniesTab(vm)
                1 -> PayoutsTab(vm)
                2 -> PeopleTab(vm)
                else -> StatsTab(vm)
            }
        }
    }
}

private val DMY_HM: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")

@Composable
private fun AdminCard(content: @Composable () -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        modifier = Modifier.fillMaxWidth(),
    ) { Column(Modifier.padding(16.dp)) { content() } }
}

@Composable
private fun CompaniesTab(vm: AdminVm) {
    val state by vm.companies.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var reject by rememberSaveable { mutableStateOf<Long?>(null) }
    UiContent(state) { list ->
        LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text("Компании на проверке", style = MaterialTheme.typography.headlineSmall) }
            if (list.isEmpty()) item { EmptyState(Icons.Outlined.TaskAlt, "Заявок нет", "Новые компании появятся здесь после регистрации.") }
            items(list, key = { it.id }) { u ->
                AdminCard {
                    Text(u.displayName, style = MaterialTheme.typography.titleMedium)
                    Text("${u.fullName} · ${Format.phone(u.phone)}", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "${u.city} · ИНН ${u.inn} · заявка ${u.createdAt.format(DMY_HM)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Проверьте ИНН в сервисе ФНС «Прозрачный бизнес» и позвоните по номеру.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { reject = u.id }, enabled = !busy) { Text("Отклонить", color = MaterialTheme.colorScheme.error) }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { vm.verify(u.id) }, enabled = !busy) { Text("Подтвердить") }
                    }
                }
            }
        }
        val target = list.firstOrNull { it.id == reject }
        if (target != null) {
            ConfirmDialog(
                title = "Отклонить заявку?",
                text = "«${target.displayName}» будет заблокирована и получит уведомление. Решение можно отменить во вкладке «Люди».",
                confirm = "Отклонить",
                onConfirm = { reject = null; vm.reject(target.id) },
                onDismiss = { reject = null },
                destructive = true,
            )
        }
    }
}

@Composable
private fun PayoutsTab(vm: AdminVm) {
    val state by vm.payouts.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clock = LocalContainer.current.clock
    var pay by rememberSaveable { mutableStateOf<Long?>(null) }
    UiContent(state) { s ->
        LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Text("Выплаты", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Receipt(Modifier.fillMaxWidth()) {
                    Text(highlighted("Ожидают выплаты"), style = MaterialTheme.typography.titleSmall)
                    Text(Format.money(s.summary.total), style = Mono.big)
                    ReceiptLine("Начислений", "${s.summary.count}")
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            vm.exportCsv { csv, _ ->
                                val stamp = clock.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm"))
                                runCatching { Intents.shareCsv(context, "nasmenu_payouts_$stamp.csv", csv) }.onFailure {
                                    android.util.Log.w("NaSmenu", "CSV export failed", it)
                                    vm.say("Не удалось открыть «Поделиться». Попробуйте ещё раз.")
                                }
                            }
                        },
                        enabled = !busy && s.summary.count > 0,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Выгрузить реестр CSV") }
                }
            }
            if (s.list.isEmpty()) item { EmptyState(Icons.Outlined.TaskAlt, "Все выплачено", "Новые начисления появятся после подтверждения смен.") }
            items(s.list, key = { it.payout.id }) { p ->
                AdminCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(p.worker.fullName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "СБП ${Format.phone(p.worker.phone)} · ${p.worker.payoutBank ?: "банк не указан"}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text(
                                "${p.shift.title} · ${Format.date(p.shift.startsAt)} · ИНН ${p.worker.inn}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Text(Format.money(p.payout.amount), style = Mono.amount)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { pay = p.payout.id }, enabled = !busy) { Text("Отметить выплаченной") }
                    }
                }
            }
        }
        val target = s.list.firstOrNull { it.payout.id == pay }
        if (target != null) {
            ConfirmDialog(
                title = "Выплата сделана?",
                text = "${Format.money(target.payout.amount)} для ${target.worker.fullName}. Исполнитель получит уведомление, и не забудьте чек самозанятого.",
                confirm = "Да, выплачено",
                onConfirm = { pay = null; vm.markPaid(target.payout.id) },
                onDismiss = { pay = null },
            )
        }
    }
}

@Composable
private fun PeopleTab(vm: AdminVm) {
    val state by vm.people.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var block by rememberSaveable { mutableStateOf<Long?>(null) }
    val rules = LocalContainer.current.rules
    Column {
        OutlinedTextField(
            value = query,
            onValueChange = { vm.query.value = it },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            placeholder = { Text("Имя, компания, телефон или ИНН") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        UiContent(state) { list ->
            LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (list.isEmpty()) item { EmptyState(Icons.Outlined.Search, "Никого не нашли", "Попробуйте часть номера или ИНН.") }
                items(list, key = { it.id }) { u -> PersonCard(u, rules.maxStrikes, busy, onToggle = { block = u.id }) }
            }
            val target = list.firstOrNull { it.id == block }
            if (target != null) {
                ConfirmDialog(
                    title = if (target.blocked) "Разблокировать?" else "Заблокировать?",
                    text = if (target.blocked) "${target.displayName} снова сможет работать через сервис. Штрафы обнулятся."
                    else "${target.displayName} не сможет записываться на смены или публиковать их.",
                    confirm = if (target.blocked) "Разблокировать" else "Заблокировать",
                    onConfirm = { block = null; vm.setBlocked(target.id, !target.blocked) },
                    onDismiss = { block = null },
                    destructive = !target.blocked,
                )
            }
        }
    }
}

@Composable
private fun PersonCard(u: User, maxStrikes: Int, busy: Boolean, onToggle: () -> Unit) {
    AdminCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(u.displayName, style = MaterialTheme.typography.titleSmall)
                Text(
                    "${if (u.isWorker) "Исполнитель" else "Работодатель"} · ${u.city} · ${Format.phone(u.phone)}",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (u.isWorker) {
                    Text("Штрафы: ${u.strikes} из $maxStrikes", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            when {
                u.demo -> Pill("демо", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                u.blocked -> Pill("заблокирован", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                u.isEmployer && !u.verified -> Pill("на проверке", extraColors.warningContainer, extraColors.warning)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onToggle, enabled = !busy) {
                Text(if (u.blocked) "Разблокировать" else "Заблокировать", color = if (u.blocked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun StatsTab(vm: AdminVm) {
    val state by vm.stats.collectAsStateWithLifecycle()
    UiContent(state) { s: Stats ->
        LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text("Статистика", style = MaterialTheme.typography.headlineSmall) }
            item {
                Receipt(Modifier.fillMaxWidth()) {
                    Text("НАСМЕНУ · СВОДКА", style = Mono.small, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    ReceiptLine("Исполнителей", "${s.workers}")
                    ReceiptLine("Компаний", "${s.employers}")
                    ReceiptLine("На проверке", "${s.employersPending}", strong = s.employersPending > 0)
                    ReceiptLine("Заблокировано", "${s.blocked}")
                    ReceiptLine("Открытых смен", "${s.openShifts}")
                    ReceiptDivider()
                    Text(highlighted("Выход на смены"), style = MaterialTheme.typography.titleSmall)
                    Text(s.fillRate?.let { "${it.toString().replace('.', ',')} %" } ?: "—", style = Mono.big)
                    Text("Доля выполненных смен среди завершившихся записей за 30 дней", style = MaterialTheme.typography.bodySmall)
                    ReceiptDivider()
                    ReceiptLine("Ждут выплаты", Format.money(s.payoutsPending))
                    ReceiptLine("Выплачено за 30 дней", Format.money(s.payoutsPaid30d))
                }
            }
            item { SectionTitle("Записи за 30 дней") }
            item {
                AdminCard {
                    if (s.bookings30d.isEmpty()) Text("Пока нет записей", style = MaterialTheme.typography.bodyMedium)
                    BookingStatus.entries.forEach { st ->
                        val n = s.bookings30d[st] ?: return@forEach
                        ReceiptLine(st.label(), "$n")
                    }
                }
            }
            item { SectionTitle("Исполнители по регионам") }
            item {
                AdminCard {
                    if (s.workersByRegion.isEmpty()) Text("Пока нет исполнителей", style = MaterialTheme.typography.bodyMedium)
                    s.workersByRegion.forEach { (region, n) -> ReceiptLine(region, "$n") }
                }
            }
        }
    }
}
