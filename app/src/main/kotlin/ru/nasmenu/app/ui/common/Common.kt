package ru.nasmenu.app.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EventAvailable
import androidx.compose.material.icons.outlined.Login
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Verified
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.nasmenu.app.AppContainer
import ru.nasmenu.app.ui.BaseVm
import ru.nasmenu.app.ui.LocalContainer
import ru.nasmenu.app.ui.LocalSnackbar
import ru.nasmenu.app.ui.Messages
import ru.nasmenu.app.ui.RootActions
import ru.nasmenu.app.ui.UiContent
import ru.nasmenu.app.ui.components.CityPickerDialog
import ru.nasmenu.app.ui.components.ConfirmDialog
import ru.nasmenu.app.ui.components.EmptyState
import ru.nasmenu.app.ui.components.InfoRow
import ru.nasmenu.app.ui.components.ListPadding
import ru.nasmenu.app.ui.components.Logo
import ru.nasmenu.app.ui.components.Pill
import ru.nasmenu.app.ui.components.RatingText
import ru.nasmenu.app.ui.components.Receipt
import ru.nasmenu.app.ui.components.ReceiptDivider
import ru.nasmenu.app.ui.components.ReceiptLine
import ru.nasmenu.app.ui.components.ScreenScaffold
import ru.nasmenu.app.ui.components.SectionTitle
import ru.nasmenu.app.ui.onboarding.AccountRow
import ru.nasmenu.app.ui.rememberVm
import ru.nasmenu.app.ui.theme.extraColors
import ru.nasmenu.core.Format
import ru.nasmenu.core.model.Notice
import ru.nasmenu.core.model.NoticeKind
import ru.nasmenu.core.model.User

// --- Профиль ---------------------------------------------------------------------------------

data class ProfileState(val user: User, val accounts: List<User>)

class ProfileVm(c: AppContainer, private val userId: Long) : BaseVm(c) {
    val state = observe { ProfileState(app.users.require(userId), app.users.accounts()) }

    fun setNotify(enabled: Boolean) = act { app.users.setNotify(userId, enabled) }

    fun setCity(city: String) = act(success = "Город изменён: $city") { app.users.setCity(userId, city) }

    fun switchTo(id: Long?) = c.session.switchTo(id)

    fun delete() = act(onSuccess = { _: Unit -> c.session.switchTo(null) }) { app.users.deleteAccount(userId) }
}

@Composable
fun ProfileTab(userId: Long, onHelp: () -> Unit, actions: RootActions) {
    val vm = rememberVm(key = "profile-$userId") { ProfileVm(it, userId) }
    Messages(vm, LocalSnackbar.current)
    val state by vm.state.collectAsStateWithLifecycle()
    var pickCity by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val rules = LocalContainer.current.rules

    UiContent(state) { s ->
        val u = s.user
        LazyColumn(contentPadding = ListPadding, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item {
                Text("Профиль", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(12.dp))
                Receipt(Modifier.fillMaxWidth()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(u.displayName, style = MaterialTheme.typography.titleLarge)
                            Text(if (u.isWorker) "Исполнитель · самозанятый" else "Работодатель", style = MaterialTheme.typography.bodyMedium)
                        }
                        RatingText(u)
                    }
                    ReceiptDivider()
                    if (u.isEmployer) ReceiptLine("Контакт", u.fullName)
                    ReceiptLine("Телефон", Format.phone(u.phone))
                    ReceiptLine("Город", u.city)
                    ReceiptLine("ИНН", u.inn)
                    if (u.isWorker) ReceiptLine("Штрафы", "${u.strikes} из ${rules.maxStrikes}", strong = u.strikes > 0)
                    if (u.isEmployer) ReceiptLine("Статус", if (u.verified) "проверена" else "на проверке", strong = !u.verified)
                    if (u.blocked) ReceiptLine("Аккаунт", "заблокирован", strong = true)
                }
            }
            if (u.isWorker) {
                item { SectionTitle("Настройки") }
                item { InfoRow(Icons.Outlined.Place, "Город: ${u.city}", secondary = "Показываем смены этого города", onClick = { pickCity = true }) }
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable(role = Role.Switch) { vm.setNotify(!u.notifyNew) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.NotificationsNone, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Новые смены в городе", style = MaterialTheme.typography.bodyLarge)
                            Text("Уведомлять, когда компания публикует смену", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = u.notifyNew, onCheckedChange = null)
                    }
                }
            }
            item { SectionTitle("Аккаунты на устройстве") }
            items(s.accounts, key = { it.id }) { a ->
                AccountRow(a, onClick = { if (a.id != u.id) vm.switchTo(a.id) }, current = a.id == u.id)
            }
            item { InfoRow(Icons.Outlined.PersonAdd, "Добавить аккаунт", secondary = "Исполнитель или компания", onClick = { vm.switchTo(null) }) }
            item { HorizontalDivider(Modifier.padding(vertical = 8.dp)) }
            item { InfoRow(Icons.AutoMirrored.Outlined.HelpOutline, "Помощь и правила", onClick = onHelp) }
            item { InfoRow(Icons.Outlined.AdminPanelSettings, "Режим администратора", secondary = "Проверка компаний, выплаты, статистика", onClick = actions.openAdmin) }
            item { InfoRow(Icons.Outlined.DeleteOutline, "Удалить аккаунт", secondary = "Личные данные будут обезличены", onClick = { confirmDelete = true }) }
            item {
                Text(
                    "НаСмену ${ru.nasmenu.app.BuildConfig.VERSION_NAME} · данные хранятся только на этом устройстве",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
        if (pickCity) CityPickerDialog(u.city, onPick = { vm.setCity(it); pickCity = false }, onDismiss = { pickCity = false })
        if (confirmDelete) {
            ConfirmDialog(
                title = "Удалить аккаунт?",
                text = "Имя, телефон и ИНН будут обезличены — это отзыв согласия на обработку данных. Сначала завершите активные смены " +
                    "и дождитесь выплат. История смен сохранится обезличенно.",
                confirm = "Удалить",
                onConfirm = { confirmDelete = false; vm.delete() },
                onDismiss = { confirmDelete = false },
                destructive = true,
            )
        }
    }
}

// --- Уведомления -----------------------------------------------------------------------------

class InboxVm(c: AppContainer, private val userId: Long) : BaseVm(c) {
    val state = observe { app.notices.forUser(userId) }

    fun markRead() = act { app.notices.markAllRead(userId) }
}

@Composable
fun InboxScreen(userId: Long, onBack: () -> Unit, onOpenShift: (Long) -> Unit) {
    val vm = rememberVm(key = "inbox-$userId") { InboxVm(it, userId) }
    val state by vm.state.collectAsStateWithLifecycle()
    // Отмечаем прочитанными при выходе: пока экран открыт, новые выделены.
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { vm.markRead() } }
    LaunchedEffect(Unit) { vm.markRead() }
    ScreenScaffold(title = "Уведомления", onBack = onBack) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            UiContent(state) { list ->
                if (list.isEmpty()) {
                    EmptyState(Icons.Outlined.NotificationsNone, "Пока тихо", "Здесь будут записи, напоминания, подтверждения и выплаты.")
                } else {
                    LazyColumn(contentPadding = ListPadding) {
                        items(list, key = { it.id }) { n ->
                            NoticeRow(n, onClick = n.shiftId?.let { id -> { onOpenShift(id) } })
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

private fun NoticeKind.icon(): ImageVector = when (this) {
    NoticeKind.NEW_SHIFT -> Icons.Outlined.WorkOutline
    NoticeKind.BOOKED, NoticeKind.CHECKED_IN, NoticeKind.CHECKED_OUT, NoticeKind.REMINDER -> Icons.Outlined.EventAvailable
    NoticeKind.CANCELLED_BY_WORKER, NoticeKind.SHIFT_CANCELLED, NoticeKind.NO_SHOW, NoticeKind.COMPANY_REJECTED -> Icons.Outlined.Cancel
    NoticeKind.CONFIRMED, NoticeKind.AUTO_CONFIRMED -> Icons.Outlined.CheckCircle
    NoticeKind.PAID -> Icons.Outlined.Payments
    NoticeKind.COMPANY_VERIFIED -> Icons.Outlined.Verified
    NoticeKind.BLOCKED -> Icons.Outlined.Block
    NoticeKind.UNBLOCKED -> Icons.Outlined.Login
    NoticeKind.RATED -> Icons.Outlined.Star
}

@Composable
private fun NoticeRow(n: Notice, onClick: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(n.kind.icon(), contentDescription = null, tint = if (n.read) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(n.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (!n.read) Pill("новое", extraColors.highlight, extraColors.onHighlight)
            }
            Text(n.body, style = MaterialTheme.typography.bodyMedium)
            Text(Format.dateTime(n.createdAt), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// --- Помощь ----------------------------------------------------------------------------------

@Composable
fun HelpScreen(onBack: () -> Unit) {
    val r = LocalContainer.current.rules
    val sections = listOf(
        "Как это работает" to "Компания публикует смену с оплатой, адресом и временем. Исполнитель записывается в одно касание, " +
            "приходит, отмечается на месте и после смены нажимает «Завершить». Работодатель подтверждает смену — оплата начисляется.",
        "Отмена записи" to "Бесплатно — не позже чем за ${r.freeCancelHours} ч до начала. Позже — штраф. Невыход без отмены — тоже штраф. " +
            "После ${r.maxStrikes} штрафов аккаунт блокируется; разблокировать может администратор.",
        "Отметка прихода" to "Открывается за ${r.checkinBeforeMin} мин до начала и закрывается через ${r.checkinAfterMin} мин после. " +
            "По геопозиции — в радиусе ${r.checkinRadiusM} м от адреса, или по 4-значному коду, который показывает работодатель. " +
            "Подменённая геопозиция не принимается.",
        "Напоминания" to "Приложение напоминает о смене за ${r.reminderBeforeMin / 60} ч до начала. Если не отметиться в течение " +
            "${r.noShowAfterMin} мин после начала, запись считается невыходом.",
        "Подтверждение и оплата" to "Работодатель подтверждает смену после её окончания. Если он не ответил за ${r.autoConfirmAfterH} ч, " +
            "смена подтверждается автоматически. Выплату по СБП делает администратор сервиса — статус виден в «Заработке».",
        "Оценки" to "В течение ${r.ratingWindowDays} дней после смены исполнитель и работодатель оценивают друг друга от 1 до 5. " +
            "Средняя оценка видна в карточках.",
        "Данные" to "Приложение работает без интернета: аккаунты, смены и выплаты хранятся только на этом телефоне и не попадают " +
            "в резервные копии. Удаление аккаунта обезличивает личные данные.",
    )
    ScreenScaffold(title = "Помощь и правила", onBack = onBack) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp)) {
            Logo()
            Spacer(Modifier.height(8.dp))
            sections.forEach { (title, text) ->
                SectionTitle(title)
                Text(text, style = MaterialTheme.typography.bodyLarge)
            }
            Spacer(Modifier.height(32.dp))
            TextButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Понятно") }
        }
    }
}
