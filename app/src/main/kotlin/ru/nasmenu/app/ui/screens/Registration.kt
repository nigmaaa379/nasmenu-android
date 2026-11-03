package ru.nasmenu.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import ru.nasmenu.app.feature.AppModel
import ru.nasmenu.app.feature.RegistrationModel
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.CardSectionTitle
import ru.nasmenu.app.ui.design.ChipButton
import ru.nasmenu.app.ui.design.ChipLabel
import ru.nasmenu.app.ui.design.CityPicker
import ru.nasmenu.app.ui.design.ContentMaxWidth
import ru.nasmenu.app.ui.design.DateTimeField
import ru.nasmenu.app.ui.design.FieldError
import ru.nasmenu.app.ui.design.FormField
import ru.nasmenu.app.ui.design.GroundAlert
import ru.nasmenu.app.ui.design.InfoNote
import ru.nasmenu.app.ui.design.MetaLine
import ru.nasmenu.app.ui.design.ReceiptCard
import ru.nasmenu.app.ui.design.ReceiptTitle
import ru.nasmenu.app.ui.design.SIcons
import ru.nasmenu.app.ui.design.SText
import ru.nasmenu.app.ui.design.SectionHeading
import ru.nasmenu.app.ui.design.SmenaButton
import ru.nasmenu.app.ui.design.SmenaSheet
import ru.nasmenu.app.ui.design.SmenaTextField
import ru.nasmenu.app.ui.design.ToggleRow
import ru.nasmenu.app.ui.design.Wordmark
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.app.ui.theme.smena
import ru.nasmenu.core.model.Role as UserRole

/** Анкета после первого входа: исполнитель или компания. */
@Composable
fun RegistrationScreen(app: AppModel) {
    val meta = app.meta ?: return
    val model = remember { RegistrationModel(app.api, meta, app.now, prefill = app.me?.prefill) }
    var showConsent by remember { mutableStateOf(false) }
    val worker = model.role == UserRole.WORKER
    val c = Theme.colors

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).systemBarsPadding().imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.padding(horizontal = Theme.gutter).padding(bottom = 32.dp).widthIn(max = ContentMaxWidth).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Wordmark()
                Spacer(Modifier.weight(1f))
                AsyncButton("Выйти", action = { app.signOut() }, kind = ButtonKind.GHOST, compact = true)
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MetaLine(if (app.isDemo) "Демо-режим · данные не сохраняются" else if (worker) "Один раз · 2 минуты" else "Один раз · 5 минут")
                SectionHeading("Регистрация")
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ChipButton(worker, onClick = { model.role = UserRole.WORKER }, modifier = Modifier.weight(1f)) {
                    ChipLabel("Ищу смены", SIcons.person)
                }
                ChipButton(!worker, onClick = { model.role = UserRole.EMPLOYER }, modifier = Modifier.weight(1f)) {
                    ChipLabel("Я компания", SIcons.company)
                }
            }
            ReceiptCard {
                ReceiptTitle(if (worker) "Анкета исполнителя" else "Анкета компании")
                if (worker) {
                    TextInput(model, "full_name", "ФИО", model.fullName, { model.fullName = it }, "Иванов Иван Иванович",
                        hint = "Как в паспорте — для выплат и договора", capitalization = KeyboardCapitalization.Words)
                    DateTimeField(
                        "Дата рождения",
                        value = model.birthDate,
                        onChange = {
                            model.birthDate = it
                            model.clearIssue("birth_date")
                        },
                        hint = "Брать смены можно с 18 лет",
                        error = model.issues["birth_date"],
                        min = model.earliestBirthDate,
                        max = model.latestBirthDate,
                        showTime = false,
                    )
                } else {
                    CompanyFields(model.company)
                    CardSectionTitle("Контакты")
                    TextInput(model, "contact_name", "Контактное лицо", model.contactName, { model.contactName = it }, "Имя и фамилия",
                        hint = "Если пусто — подписант договора", capitalization = KeyboardCapitalization.Words)
                }
                TextInput(model, "phone", "Телефон", model.phone, { model.phone = it }, "+7 978 123-45-67",
                    hint = if (worker) "Сюда придёт оплата по СБП" else "Для связи по сменам", keyboard = KeyboardType.Phone)
                FormField("Город", error = model.issues["city"]) {
                    CityPicker(meta, model.city, onSelect = {
                        model.city = it
                        model.clearIssue("city")
                    })
                }
                if (worker) {
                    TextInput(model, "inn", "ИНН", model.inn, { model.inn = it }, "123456789012",
                        hint = "12 цифр. Проверим в ФНС, что вы самозанятый или ИП", keyboard = KeyboardType.Number)
                    InfoNote(
                        "Брать смены могут только самозанятые или ИП — так заказчик платит вам напрямую, без трудового договора. " +
                            meta.tax.howToRegister,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ToggleRow(model.consent, onChange = {
                        model.consent = it
                        model.clearIssue("consent")
                    }) {
                        SText("Согласен на обработку персональных данных", TextRole.CALLOUT, color = c.ink)
                    }
                    androidx.compose.material3.Text(
                        "Прочитать согласие",
                        style = smena(TextRole.CAPTION_BOLD).copy(textDecoration = TextDecoration.Underline),
                        color = c.ink,
                        modifier = Modifier.clickable(role = Role.Button) { showConsent = true }.padding(vertical = 12.dp),
                    )
                    model.issues["consent"]?.let { FieldError(it) }
                }
            }
            model.errorMessage?.let { GroundAlert(it) }
            AsyncButton(
                if (worker) "Зарегистрироваться" else "Отправить на проверку",
                action = { model.submit()?.let { app.didRegister(it) } },
                kind = ButtonKind.PAPER,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
    if (showConsent) {
        SmenaSheet("Согласие", onDismiss = { showConsent = false }, closeLabel = "Готово") {
            SText(meta.consentText, TextRole.CALLOUT, color = c.ink)
        }
    }
}

@Composable
private fun TextInput(
    model: RegistrationModel,
    field: String,
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    hint: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
) {
    FormField(label, hint = hint, error = model.issues[field]) {
        SmenaTextField(
            value,
            onValueChange = {
                onChange(it)
                model.clearIssue(field)
            },
            placeholder = placeholder,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard, capitalization = capitalization, imeAction = ImeAction.Next,
                autoCorrectEnabled = keyboard == KeyboardType.Text && capitalization == KeyboardCapitalization.Sentences),
        )
    }
}
