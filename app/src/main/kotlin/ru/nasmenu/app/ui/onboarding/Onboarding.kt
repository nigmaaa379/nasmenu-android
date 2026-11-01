package ru.nasmenu.app.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Business
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.selection.toggleable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import ru.nasmenu.app.AppContainer
import ru.nasmenu.app.ui.BaseVm
import ru.nasmenu.app.ui.LocalSnackbar
import ru.nasmenu.app.ui.Messages
import ru.nasmenu.app.ui.RootActions
import ru.nasmenu.app.ui.Ui
import ru.nasmenu.app.ui.components.CityPickerDialog
import ru.nasmenu.app.ui.components.FormField
import ru.nasmenu.app.ui.components.Logo
import ru.nasmenu.app.ui.components.Pill
import ru.nasmenu.app.ui.components.PickerField
import ru.nasmenu.app.ui.components.ReceiptDivider
import ru.nasmenu.app.ui.components.ReceiptLine
import ru.nasmenu.app.ui.components.Receipt
import ru.nasmenu.app.ui.components.ScreenScaffold
import ru.nasmenu.app.ui.components.SectionTitle
import ru.nasmenu.app.ui.components.highlighted
import ru.nasmenu.app.ui.rememberVm
import ru.nasmenu.app.ui.theme.Brand
import ru.nasmenu.app.ui.theme.Mono
import ru.nasmenu.core.Field
import ru.nasmenu.core.model.User
import ru.nasmenu.core.service.EmployerForm
import ru.nasmenu.core.service.WorkerForm

class OnboardingVm(c: AppContainer) : BaseVm(c) {
    val accounts = observe { app.users.accounts() }

    /** Демо: заполняем базу примерами и открываем аккаунт демо-исполнителя. */
    fun demo() = act(onSuccess = { user: User? -> user?.let { c.session.switchTo(it.id) } }) {
        app.demo.seed()
        app.users.accounts().firstOrNull { it.demo && it.isWorker }
    }

    fun registerWorker(form: WorkerForm) =
        act(onSuccess = { user: User -> c.session.switchTo(user.id) }) { app.users.registerWorker(form) }

    fun registerEmployer(form: EmployerForm) =
        act(onSuccess = { user: User -> c.session.switchTo(user.id) }) { app.users.registerEmployer(form) }

    fun open(id: Long) = c.session.switchTo(id)
}

@Composable
fun Onboarding(actions: RootActions) {
    val nav = rememberNavController()
    NavHost(nav, startDestination = "welcome") {
        composable("welcome") {
            WelcomeScreen(
                onWorker = { nav.navigate("worker") },
                onEmployer = { nav.navigate("employer") },
                onAdmin = actions.openAdmin,
            )
        }
        composable("worker") { RegisterWorkerScreen(onBack = { nav.popBackStack() }) }
        composable("employer") { RegisterEmployerScreen(onBack = { nav.popBackStack() }) }
    }
}

@Composable
fun WelcomeScreen(onWorker: () -> Unit, onEmployer: () -> Unit, onAdmin: () -> Unit) {
    val vm = rememberVm { OnboardingVm(it) }
    Messages(vm, LocalSnackbar.current)
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).statusBarsPadding().navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Logo(markSize = 34.dp, fontSize = 26.sp)
        Spacer(Modifier.height(20.dp))
        Surface(color = Brand.Cobalt, contentColor = androidx.compose.ui.graphics.Color.White, shape = RoundedCornerShape(28.dp)) {
            Column(Modifier.padding(22.dp)) {
                Text(
                    "Подработка рядом.\nДеньги — за смену.",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "Склады, кафе, отели и стройки Крыма, ДНР и ЛНР. Без собеседований: записались, " +
                        "отметились на месте — получили оплату.",
                    style = MaterialTheme.typography.bodyLarge,
                )
                Spacer(Modifier.height(18.dp))
                Receipt(Modifier.fillMaxWidth()) {
                    ReceiptLine("Склад «Таврида»", "08:00–20:00")
                    ReceiptLine("Смена", "12 ч")
                    ReceiptDivider()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(highlighted("К выплате"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text("3\u00A0200\u00A0₽", style = Mono.amount)
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        Button(onClick = onWorker, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Ищу подработку") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onEmployer, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Я работодатель") }
        Spacer(Modifier.height(4.dp))
        TextButton(onClick = vm::demo, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Посмотреть на демо-данных") }

        val list = (accounts as? Ui.Ready)?.value.orEmpty()
        if (list.isNotEmpty()) {
            SectionTitle("Аккаунты на этом устройстве", Modifier.padding(top = 12.dp))
            list.forEach { AccountRow(it, onClick = { vm.open(it.id) }) }
        }
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = onAdmin, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Icon(Icons.Outlined.AdminPanelSettings, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Режим администратора")
        }
    }
}

/** Строка аккаунта устройства — для входа и переключения. */
@Composable
fun AccountRow(user: User, onClick: () -> Unit, modifier: Modifier = Modifier, current: Boolean = false) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (user.isWorker) Icons.Outlined.Person else Icons.Outlined.Business, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(user.displayName, style = MaterialTheme.typography.titleSmall)
                Text(
                    (if (user.isWorker) "Исполнитель" else "Работодатель") + " · " + user.city,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (user.demo) {
                Pill("демо", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer)
                Spacer(Modifier.width(6.dp))
            }
            if (current) Pill("открыт", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
            else Icon(Icons.Outlined.ChevronRight, contentDescription = null)
        }
    }
}

/** Дата рождения: подставляем точки, пока человек вводит цифры. */
internal fun formatDateInput(raw: String): String {
    val digits = raw.filter { it.isDigit() }.take(8)
    return buildString {
        digits.forEachIndexed { i, ch ->
            if (i == 2 || i == 4) append('.')
            append(ch)
        }
    }
}

@Composable
private fun ConsentRow(checked: Boolean, onChange: (Boolean) -> Unit, error: String?) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange)
            .semantics { contentDescription = "Согласие на обработку персональных данных" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(Modifier.width(12.dp))
        Text(
            "Согласен(на) на обработку персональных данных для подбора смен и выплат. Данные хранятся только на этом телефоне.",
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}

@Composable
fun RegisterWorkerScreen(onBack: () -> Unit) {
    val vm = rememberVm(key = "register-worker") { OnboardingVm(it) }
    Messages(vm, LocalSnackbar.current)
    val errors by vm.fieldErrors.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var name by rememberSaveable { mutableStateOf("") }
    var birth by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var city by rememberSaveable { mutableStateOf("") }
    var inn by rememberSaveable { mutableStateOf("") }
    var consent by rememberSaveable { mutableStateOf(false) }
    var pickCity by rememberSaveable { mutableStateOf(false) }
    val submit = { vm.registerWorker(WorkerForm(name, birth, phone, city, inn, consent)) }

    ScreenScaffold(title = "Регистрация исполнителя", onBack = onBack) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Text(
                "Работать через сервис могут самозанятые от 18 лет. Это займёт минуту.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            FormField("ФИО", name, { name = it; vm.clearFieldError(Field.FULL_NAME) }, error = errors[Field.FULL_NAME],
                capitalization = KeyboardCapitalization.Words, placeholder = "Иванов Иван Иванович")
            FormField("Дата рождения", birth, { birth = formatDateInput(it); vm.clearFieldError(Field.BIRTH_DATE) },
                error = errors[Field.BIRTH_DATE], keyboardType = KeyboardType.Number, placeholder = "ДД.ММ.ГГГГ")
            FormField("Телефон", phone, { phone = it; vm.clearFieldError(Field.PHONE) }, error = errors[Field.PHONE],
                keyboardType = KeyboardType.Phone, placeholder = "+7 978 123-45-67")
            PickerField("Город", city, onClick = { pickCity = true }, error = errors[Field.CITY], hint = "Покажем смены в этом городе")
            FormField("ИНН самозанятого", inn, { inn = it; vm.clearFieldError(Field.INN) }, error = errors[Field.INN],
                keyboardType = KeyboardType.Number, hint = "12 цифр. Нужен для выплат и чеков", onDone = submit)
            ConsentRow(consent, { consent = it; vm.clearFieldError(Field.CONSENT) }, errors[Field.CONSENT])
            Spacer(Modifier.height(12.dp))
            Button(onClick = submit, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Зарегистрироваться") }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (pickCity) {
        CityPickerDialog(city.ifEmpty { null }, onPick = { city = it; pickCity = false; vm.clearFieldError(Field.CITY) }, onDismiss = { pickCity = false })
    }
}

@Composable
fun RegisterEmployerScreen(onBack: () -> Unit) {
    val vm = rememberVm(key = "register-employer") { OnboardingVm(it) }
    Messages(vm, LocalSnackbar.current)
    val errors by vm.fieldErrors.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    var company by rememberSaveable { mutableStateOf("") }
    var contact by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var city by rememberSaveable { mutableStateOf("") }
    var inn by rememberSaveable { mutableStateOf("") }
    var consent by rememberSaveable { mutableStateOf(false) }
    var pickCity by rememberSaveable { mutableStateOf(false) }
    val submit = { vm.registerEmployer(EmployerForm(company, contact, phone, city, inn, consent)) }

    ScreenScaffold(title = "Регистрация компании", onBack = onBack) { padding ->
        Column(
            Modifier.padding(padding).fillMaxSize().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Top,
        ) {
            Text(
                "После регистрации компанию проверит администратор — затем можно публиковать смены.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            FormField("Название компании", company, { company = it; vm.clearFieldError(Field.COMPANY_NAME) },
                error = errors[Field.COMPANY_NAME], placeholder = "ООО «Таврида»")
            FormField("Контактное лицо", contact, { contact = it; vm.clearFieldError(Field.CONTACT_NAME) },
                error = errors[Field.CONTACT_NAME], capitalization = KeyboardCapitalization.Words)
            FormField("Телефон", phone, { phone = it; vm.clearFieldError(Field.PHONE) }, error = errors[Field.PHONE],
                keyboardType = KeyboardType.Phone, placeholder = "+7 978 123-45-67")
            PickerField("Город", city, onClick = { pickCity = true }, error = errors[Field.CITY])
            FormField("ИНН", inn, { inn = it; vm.clearFieldError(Field.INN) }, error = errors[Field.INN],
                keyboardType = KeyboardType.Number, hint = "10 цифр для организации или 12 — для ИП", onDone = submit)
            ConsentRow(consent, { consent = it; vm.clearFieldError(Field.CONSENT) }, errors[Field.CONSENT])
            Spacer(Modifier.height(12.dp))
            Button(onClick = submit, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Отправить на проверку") }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (pickCity) {
        CityPickerDialog(city.ifEmpty { null }, onPick = { city = it; pickCity = false; vm.clearFieldError(Field.CITY) }, onDismiss = { pickCity = false })
    }
}
