package ru.nasmenu.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import ru.nasmenu.app.feature.CompanyFormModel
import ru.nasmenu.app.ui.design.CardSectionTitle
import ru.nasmenu.app.ui.design.ChipButton
import ru.nasmenu.app.ui.design.ChipLabel
import ru.nasmenu.app.ui.design.FieldError
import ru.nasmenu.app.ui.design.FormField
import ru.nasmenu.app.ui.design.InfoNote
import ru.nasmenu.app.ui.design.LeaderRow
import ru.nasmenu.app.ui.design.SIcons
import ru.nasmenu.app.ui.design.SText
import ru.nasmenu.app.ui.design.SmenaTextField
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.StatusTone

/**
 * Реквизиты компании для договоров и актов. ИНН и БИК ищутся в справочнике сами, как только набраны целиком;
 * если справочник не подключён — всё заполняется вручную.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompanyFields(model: CompanyFormModel) {
    val c = Theme.colors
    // Автозаполнение: ждём паузы в наборе, чтобы не искать на каждой цифре.
    LaunchedEffect(model.inn, model.legalForm) {
        if (model.innReadyForLookup) {
            delay(LOOKUP_DEBOUNCE_MS)
            model.findByInn()
        }
    }
    LaunchedEffect(model.bik) {
        if (model.bikReadyForLookup) {
            delay(LOOKUP_DEBOUNCE_MS)
            model.findBank()
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (model.innLocked) {
            LeaderRow("Форма", model.meta.legalForms.firstOrNull { it.code == model.legalForm }?.title ?: model.legalForm,
                icon = SIcons.company)
            LeaderRow(if (model.isIndividual) "ИНН ИП" else "ИНН компании", model.inn, icon = SIcons.document)
            model.issues["company.inn"]?.let { FieldError(it) }
        } else {
            FormField("Кто заключает договор", error = model.issues["company.legal_form"]) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    model.meta.legalForms.forEach { form ->
                        ChipButton(model.legalForm == form.code, onClick = { model.selectForm(form.code) },
                            modifier = Modifier.weight(1f), onGround = false) {
                            ChipLabel(if (form.code == "ip") "ИП" else "ООО, АО")
                        }
                    }
                }
            }
            Input(model, "inn", if (model.isIndividual) "ИНН ИП" else "ИНН компании", model.inn, { model.inn = it },
                if (model.isIndividual) "123456789012" else "7707083893",
                hint = when {
                    model.isLookingUp -> "Ищем в ЕГРЮЛ/ЕГРИП…"
                    model.meta.lookupEnabled -> (if (model.isIndividual) "12 цифр" else "10 цифр") + " — остальное заполним по ЕГРЮЛ/ЕГРИП"
                    else -> if (model.isIndividual) "12 цифр" else "10 цифр"
                },
                keyboard = KeyboardType.Number)
        }
        model.lookupWarning?.let { InfoNote(it, icon = SIcons.warning, tone = StatusTone.NEGATIVE) }
        model.lookupNote?.let { InfoNote(it) }
        Input(model, "full_name", "Полное наименование", model.fullName, { model.fullName = it },
            if (model.isIndividual) "Индивидуальный предприниматель Иванов Иван Иванович"
            else "Общество с ограниченной ответственностью «Южный склад»",
            capitalization = KeyboardCapitalization.Sentences, singleLine = false)
        Input(model, "short_name", "Краткое наименование", model.shortName, { model.shortName = it },
            if (model.isIndividual) "ИП Иванов И. И." else "ООО «Южный склад»",
            hint = "Так компанию увидят исполнители", capitalization = KeyboardCapitalization.Sentences)
        if (!model.isIndividual) {
            Input(model, "kpp", "КПП", model.kpp, { model.kpp = it }, "910201001", keyboard = KeyboardType.Number)
        }
        Input(model, "ogrn", if (model.isIndividual) "ОГРНИП" else "ОГРН", model.ogrn, { model.ogrn = it },
            if (model.isIndividual) "15 цифр" else "13 цифр", keyboard = KeyboardType.Number)
        Input(model, "legal_address", "Юридический адрес", model.legalAddress, { model.legalAddress = it },
            "295000, г. Симферополь, ул. Киевская, д. 1",
            hint = if (model.isIndividual) "Для ИП — по желанию" else null,
            capitalization = KeyboardCapitalization.Sentences, singleLine = false)

        CardSectionTitle("Кто подписывает договор")
        Input(model, "signatory_name", "ФИО подписанта", model.signatoryName, { model.signatoryName = it },
            "Иванов Иван Иванович", capitalization = KeyboardCapitalization.Words)
        Input(model, "signatory_position", "Должность", model.signatoryPosition, { model.signatoryPosition = it },
            if (model.isIndividual) CompanyFormModel.IP_POSITION else "Генеральный директор",
            capitalization = KeyboardCapitalization.Sentences)
        FormField("Действует на основании", error = model.issues["company.signatory_basis"]) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                model.bases.forEach { basis ->
                    ChipButton(model.signatoryBasis == basis.code, onClick = { model.selectBasis(basis.code) }, onGround = false) {
                        ChipLabel(basis.title)
                    }
                }
            }
        }
        if (model.needsDoc) {
            Input(model, "signatory_doc", "Доверенность", model.signatoryDoc, { model.signatoryDoc = it },
                "№ 12 от 01.02.2026", capitalization = KeyboardCapitalization.Sentences)
        }

        CardSectionTitle("Банк")
        Input(model, "bik", "БИК", model.bik, { model.bik = it }, "044525225",
            hint = if (model.isLookingUpBank) "Ищем банк…" else "9 цифр — банк и корр. счёт подставим сами",
            keyboard = KeyboardType.Number)
        Input(model, "bank_name", "Банк", model.bankName, { model.bankName = it }, "ПАО Сбербанк",
            capitalization = KeyboardCapitalization.Sentences)
        Input(model, "corr_account", "Корр. счёт", model.corrAccount, { model.corrAccount = it }, "30101810400000000225",
            keyboard = KeyboardType.Number)
        Input(model, "account", "Расчётный счёт", model.account, { model.account = it }, "40702810…",
            hint = "20 цифр, начинается с 40702 у ООО и 40802 у ИП", keyboard = KeyboardType.Number)
        Input(model, "doc_email", "Почта для документов", model.docEmail, { model.docEmail = it }, "docs@company.ru",
            hint = "Сюда придут договор, акты и счета", keyboard = KeyboardType.Email)
        SText("Реквизиты попадут в договор с исполнителями и в акты. Проверим их перед публикацией первой смены.",
            TextRole.CAPTION, color = c.inkSoft)
    }
}

@Composable
private fun Input(
    model: CompanyFormModel,
    field: String,
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    hint: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    singleLine: Boolean = true,
) {
    FormField(label, hint = hint, error = model.issues["company.$field"]) {
        SmenaTextField(
            value,
            onValueChange = {
                onChange(it)
                model.clearIssue(field)
            },
            placeholder = placeholder,
            singleLine = singleLine,
            maxLines = if (singleLine) 1 else 3,
            keyboardOptions = KeyboardOptions(keyboardType = keyboard, capitalization = capitalization, imeAction = ImeAction.Next,
                autoCorrectEnabled = keyboard == KeyboardType.Text && capitalization == KeyboardCapitalization.Sentences),
        )
    }
}

private const val LOOKUP_DEBOUNCE_MS = 400L
