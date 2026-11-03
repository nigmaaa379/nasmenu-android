package ru.nasmenu.app.ui.screens

import ru.nasmenu.app.ui.design.DashedDivider
import ru.nasmenu.app.ui.design.DoubleRule
import ru.nasmenu.app.ui.design.ReceiptTotal
import ru.nasmenu.app.ui.design.ToggleRow
import ru.nasmenu.core.domain.BusinessText
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import ru.nasmenu.app.env.LocationException
import ru.nasmenu.app.env.rememberLocationProvider
import ru.nasmenu.app.feature.Notice
import ru.nasmenu.app.feature.ShiftFormModel
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.CityPicker
import ru.nasmenu.app.ui.design.ConfirmDialog
import ru.nasmenu.app.ui.design.DateTimeField
import ru.nasmenu.app.ui.design.FieldError
import ru.nasmenu.app.ui.design.FormField
import ru.nasmenu.app.ui.design.GroundAlert
import ru.nasmenu.app.ui.design.GroundScreen
import ru.nasmenu.app.ui.design.InfoNote
import ru.nasmenu.app.ui.design.LeaderRow
import ru.nasmenu.app.ui.design.PinMap
import ru.nasmenu.app.ui.design.ReceiptCard
import ru.nasmenu.app.ui.design.ReceiptTitle
import ru.nasmenu.app.ui.design.SIcons
import ru.nasmenu.app.ui.design.SText
import ru.nasmenu.app.ui.design.SmenaButton
import ru.nasmenu.app.ui.design.SmenaTextField
import ru.nasmenu.app.ui.design.Stepper
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.StatusTone
import ru.nasmenu.core.model.FundingStatus

/** Новая смена: что и где, время и оплата. Полноэкранная форма поверх вкладок. */
@Composable
fun ShiftFormScreen(state: MainTabsState) {
    val app = state.app
    val meta = app.meta ?: return
    val model = remember { ShiftFormModel(app.api, meta, app.profile?.city ?: "", app.now, app.profile?.tariff) }
    var payText by remember { mutableStateOf(model.pay.toString()) }
    var confirmClose by remember { mutableStateOf(false) }
    var camera by remember { mutableIntStateOf(0) }
    var locationIssue by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val location = rememberLocationProvider()
    val rules = meta.rules
    val issues = model.issues

    fun close() {
        focus.clearFocus()
        state.formOpen = false
    }
    fun requestClose() = if (model.hasEdits) confirmClose = true else close()
    BackHandler { requestClose() }

    GroundScreen(
        title = "Новая смена",
        spacing = 16.dp,
        inlineTitle = true,
        navigation = { TextButton(onClick = { requestClose() }) { SText("Отмена", TextRole.BODY_BOLD, color = Theme.colors.onGround) } },
    ) {
        item {
            ReceiptCard {
                ReceiptTitle("Что и где")
                FormField("Название", hint = "Например, «Сборщик заказов» или «Официант на банкет»", error = issues["title"]) {
                    SmenaTextField(model.title, { model.title = it }, placeholder = "Кем работать",
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next))
                }
                CategoryField(model)
                FormField("Город", error = issues["city"]) {
                    CityPicker(meta, model.city, onSelect = {
                        model.city = it
                        camera++
                    })
                }
                FormField("Адрес", hint = "Улица, дом, вход — как найти место", error = issues["address"]) {
                    SmenaTextField(model.address, { model.address = it }, placeholder = "ул. Киевская, 1",
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next))
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SText("Точка на карте", TextRole.CAPTION_BOLD, color = Theme.colors.inkSoft, uppercase = true, tracking = 0.4f)
                    PinMap(
                        model.lat, model.lon,
                        height = 220.dp,
                        zoom = 14.5,
                        borderColor = if (issues["location"] == null) Theme.colors.ink.copy(alpha = 0.35f) else Theme.colors.negative,
                        description = "Карта. Нажмите, чтобы поставить метку смены",
                        onPick = { lat, lon ->
                            model.lat = lat
                            model.lon = lon
                            locationIssue = null
                        },
                        recenterKey = camera,
                    )
                    val issue = issues["location"] ?: locationIssue
                    if (issue != null) {
                        FieldError(issue)
                    } else {
                        SText("Нажмите на карту у входа. По этой точке проверяется геопозиция при отметке прихода (радиус ${rules.checkinRadiusM}${Format.NBSP}м).",
                            TextRole.CAPTION, color = Theme.colors.inkSoft)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AsyncButton("Я здесь", action = {
                            try {
                                val (lat, lon) = location.current(verified = false)
                                model.lat = lat
                                model.lon = lon
                                locationIssue = null
                                camera++
                            } catch (e: LocationException) {
                                locationIssue = "Геопозиция недоступна. Поставьте метку на карте вручную."
                            }
                        }, kind = ButtonKind.OUTLINE, compact = true, icon = SIcons.location)
                        SmenaButton("Центр города", onClick = {
                            model.useCityCenter()
                            camera++
                        }, kind = ButtonKind.OUTLINE, compact = true, icon = SIcons.scope)
                    }
                }
            }
        }
        item {
            val now = app.now()
            ReceiptCard {
                ReceiptTitle("Время и оплата")
                DateTimeField("Начало", model.startsAt, onChange = { model.moveStart(it) }, hint = "Время московское",
                    error = issues["starts_at"], min = now, max = now.plusSeconds(rules.maxAheadDays * 86_400L))
                DateTimeField("Окончание", model.endsAt, onChange = { model.endsAt = it }, error = issues["ends_at"], min = model.startsAt)
                LeaderRow("Длительность", Format.hours(model.hours), icon = SIcons.hourglass)
                FormField("Оплата за смену, ₽", hint = "От ${Format.money(rules.minPay)} до ${Format.money(rules.maxPay)}", error = issues["pay"]) {
                    SmenaTextField(payText, { text ->
                        payText = text.filter(Char::isDigit).take(7)
                        model.pay = payText.toIntOrNull() ?: 0
                    }, placeholder = "2500", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next))
                }
                LeaderRow("В час", Format.money(model.hourlyPay), icon = SIcons.speed)
                FormField("Мест", error = issues["slots"]) {
                    Stepper(model.slots, 1..maxOf(1, rules.maxSlots), onChange = { model.slots = it }, modifier = Modifier.padding(vertical = 4.dp)) {
                        SText(Format.count(model.slots, "человек", "человека", "человек"), TextRole.BODY_BOLD, color = Theme.colors.ink)
                    }
                }
                FormField("Описание", hint = "Что делать, дресс-код, что взять с собой", error = issues["description"]) {
                    SmenaTextField(model.description, { model.description = it }, placeholder = "Необязательно", singleLine = false,
                        maxLines = 8, minLines = 3,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
                }
            }
        }
        if (model.tariffsEnabled) {
            item { PriceCard(model) }
        }
        if (model.needsPrepayment) {
            item {
                InfoNote(
                    "Безопасная сделка: смену нужно оплатить заранее — ${Format.money(model.prepaymentTotal)} " +
                        "(${Format.money(model.pay)} × ${Format.count(model.slots, "место", "места", "мест")}" +
                        (if (model.tariffsEnabled) " и услуги сервиса" else "") + "). " +
                        "Деньги хранятся у платёжного партнёра и уходят исполнителю по СБП только после подтверждения смены. " +
                        "Не пригодившееся вернётся вам.",
                    icon = SIcons.shield, tone = StatusTone.ACCENT,
                )
            }
        }
        model.errorMessage?.let { item { GroundAlert(it) } }
        item {
            val label = if (model.needsPrepayment) "Создать и оплатить · ${Format.money(model.prepaymentTotal)}"
            else "Опубликовать · ${Format.money(model.pay)}"
            AsyncButton(label, action = {
                focus.clearFocus()
                val shift = model.submit()
                if (shift != null) {
                    state.employerShifts.insert(shift)
                    if (shift.funding?.status == FundingStatus.UNFUNDED) {
                        // Сразу к оплате: без неё смена не попадёт в ленту исполнителей.
                        state.push(Route.Roster(shift))
                        app.notice = Notice("Смена создана. Оплатите её — после оплаты исполнители увидят смену в ленте.", Notice.Style.INFO)
                    } else {
                        app.notice = Notice("Смена опубликована. Исполнители города получат уведомление.")
                    }
                    close()
                }
            }, kind = ButtonKind.PAPER, modifier = Modifier.fillMaxWidth())
        }
    }
    if (confirmClose) {
        ConfirmDialog("Закрыть без публикации?", "Введённые данные не сохранятся.", "Закрыть", "Продолжить",
            onConfirm = { close() }, onDismiss = { confirmClose = false })
    }
}

@Composable
private fun CategoryField(model: ShiftFormModel) {
    var open by remember { mutableStateOf(false) }
    val title = model.meta.category(model.category)?.title ?: "Выберите"
    FormField("Вид работы", error = model.issues["category"]) {
        Box {
            Row(
                Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clickable(role = Role.DropdownList) { open = true }
                    .semantics(mergeDescendants = true) {
                        contentDescription = "Вид работы"
                        stateDescription = title
                    },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(SIcons.category(model.category), null, tint = Theme.colors.ink, modifier = Modifier.size(18.dp))
                SText(title, TextRole.BODY, color = Theme.colors.ink, modifier = Modifier.weight(1f))
                Icon(SIcons.unfold, null, tint = Theme.colors.ink, modifier = Modifier.size(16.dp))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = Theme.colors.paper) {
                model.meta.categories.forEach { category ->
                    DropdownMenuItem(
                        leadingIcon = { Icon(SIcons.category(category.code), null, tint = Theme.colors.ink) },
                        text = {
                            SText(category.title, if (category.code == model.category) TextRole.BODY_BOLD else TextRole.BODY, color = Theme.colors.ink)
                        },
                        trailingIcon = if (category.code == model.category) {
                            { Icon(SIcons.success, null, tint = Theme.colors.pink) }
                        } else null,
                        onClick = {
                            open = false
                            model.category = category.code
                        },
                    )
                }
            }
        }
    }
}

/** Опции смены и расшифровка цены по тарифу компании — те же формулы, что на сервере. */
@Composable
private fun PriceCard(model: ShiftFormModel) {
    val b = model.breakdown
    val rates = model.rates
    val extras = model.meta.pricing.extras
    val tariffTitle = model.tariff?.title ?: model.meta.pricing.tariff(null)?.title ?: "Старт"
    ReceiptCard {
        ReceiptTitle("Опции и цена")
        OptionToggle("Гарантия выхода", if (model.guaranteeIncluded) "Входит в тариф «$tariffTitle»: замена или возврат денег"
            else "+${BusinessText.percent(rates.guaranteePct)} — найдём замену или вернём деньги за невыход",
            checked = model.guarantee || model.guaranteeIncluded, enabled = !model.guaranteeIncluded) { model.guarantee = it }
        OptionToggle("Срочно", "+${Format.money(extras.urgentFee)} — наверх ленты и рассылка сразу", model.urgent) { model.urgent = it }
        OptionToggle("Страховка от несчастного случая", "${Format.money(extras.insuranceFee)} за человека на смену", model.insurance) {
            model.insurance = it
        }
        OptionToggle("Только своей команде", "Комиссия ${BusinessText.percent(rates.teamPct)} вместо ${BusinessText.percent(rates.newPct)}; " +
            "увидят только исполнители из команды", model.teamOnly) { model.teamOnly = it }
        DashedDivider()
        LeaderRow("Выплаты исполнителям", Format.money(b.amount), icon = SIcons.people)
        LeaderRow("Комиссия ${BusinessText.percent(b.commissionPct)}", Format.money(b.commission), icon = SIcons.ruble)
        if (b.guarantee > 0) LeaderRow("Гарантия выхода", Format.money(b.guarantee), icon = SIcons.shield)
        if (b.urgent > 0) LeaderRow("Срочно", Format.money(b.urgent), icon = SIcons.speed)
        if (b.insurance > 0) LeaderRow("Страховка", Format.money(b.insurance), icon = SIcons.verified)
        if (b.vat > 0) LeaderRow("НДС ${BusinessText.percent(rates.vatPct)} на услуги", Format.money(b.vat))
        DoubleRule()
        ReceiptTotal("Итого", Format.money(b.total))
        SText(
            if (model.teamOnly) "Тариф «$tariffTitle». Смену увидят и возьмут только исполнители вашей команды."
            else "Тариф «$tariffTitle». В резерв — по ставке новой пары; за исполнителей из своей команды спишется " +
                "${BusinessText.percent(rates.teamPct)}, разница вернётся после смены. Никто не вышел — услуги не оплачиваются.",
            TextRole.CAPTION, color = Theme.colors.inkSoft,
        )
    }
}

@Composable
private fun OptionToggle(title: String, hint: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    ToggleRow(checked, onChange = { if (enabled) onChange(it) }) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SText(title, TextRole.CALLOUT, color = Theme.colors.ink)
            SText(hint, TextRole.CAPTION, color = Theme.colors.inkSoft)
        }
    }
}
