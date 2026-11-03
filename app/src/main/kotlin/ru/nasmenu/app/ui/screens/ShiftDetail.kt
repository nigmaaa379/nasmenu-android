package ru.nasmenu.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import ru.nasmenu.app.feature.ShiftDetailModel
import ru.nasmenu.app.ui.design.AsyncButton
import ru.nasmenu.app.ui.design.BottomActionBar
import ru.nasmenu.app.ui.design.ButtonKind
import ru.nasmenu.app.ui.design.CardSectionTitle
import ru.nasmenu.app.ui.design.CategoryIcon
import ru.nasmenu.app.ui.design.DashedDivider
import ru.nasmenu.app.ui.design.Dial
import ru.nasmenu.app.ui.design.DoubleRule
import ru.nasmenu.app.ui.design.ErrorState
import ru.nasmenu.app.ui.design.GroundScreen
import ru.nasmenu.app.ui.design.GuaranteedBadge
import ru.nasmenu.app.ui.design.InfoNote
import ru.nasmenu.app.ui.design.LeaderRow
import ru.nasmenu.app.ui.design.LoadingState
import ru.nasmenu.app.ui.design.MarkedText
import ru.nasmenu.app.ui.design.PaperCard
import ru.nasmenu.app.ui.design.PinMap
import ru.nasmenu.app.ui.design.ReceiptCard
import ru.nasmenu.app.ui.design.ReceiptTitle
import ru.nasmenu.app.ui.design.ReceiptTotal
import ru.nasmenu.app.ui.design.SIcons
import ru.nasmenu.app.ui.design.SText
import ru.nasmenu.app.ui.design.SmenaButton
import ru.nasmenu.app.ui.design.StatusBadge
import ru.nasmenu.app.ui.design.TitleBlock
import ru.nasmenu.app.ui.design.semanticsHeading
import ru.nasmenu.app.ui.theme.TextRole
import ru.nasmenu.app.ui.theme.Theme
import ru.nasmenu.core.domain.Bookability
import ru.nasmenu.core.domain.EscrowText
import ru.nasmenu.core.domain.Format
import ru.nasmenu.core.domain.StatusTone
import ru.nasmenu.core.model.Shift
import java.time.Instant

/** Подробности смены и запись в один шаг. */
@Composable
fun ShiftDetailScreen(route: Route.ShiftDetail, state: MainTabsState) {
    val app = state.app
    val model = remember(route.shiftId) {
        ShiftDetailModel(app.api, route.shiftId, route.preview, app.role, app.rules, app.now, { app.profile?.tax }, app::refreshMe)
    }
    LaunchedEffect(model) { model.load() }
    val rules = app.rules
    val shift = model.shift
    GroundScreen(
        title = "Смена",
        onBack = { state.pop() },
        onRefresh = { model.load() },
        notice = model.notice,
        onNoticeDismiss = { model.notice = null },
        bottomBar = { DetailActionBar(model, state) },
    ) {
        val error = model.errorMessage
        if (shift == null) {
            item { if (error != null) ErrorState(error) { model.load() } else LoadingState() }
            return@GroundScreen
        }
        item { Spacer(Modifier.size(0.dp)) }
        item { ShiftReceipt(shift, app.now()) }
        if (shift.description.isNotEmpty()) {
            item {
                PaperCard {
                    CardSectionTitle("О работе")
                    SText(shift.description, TextRole.BODY, color = Theme.colors.ink)
                }
            }
        }
        item { ShiftMapCard(shift) }
        if (shift.funded && app.meta?.escrow?.enabled == true) {
            item {
                InfoNote(
                    "${EscrowText.GUARANTEED_HINT} Если работодатель не подтвердит смену, оплата придёт автоматически через " +
                        "${Format.count(app.meta?.escrow?.autoReleaseH ?: 24, "час", "часа", "часов")} после её окончания. " +
                        "Если что-то пошло не так — откройте спор в «Моих сменах».",
                    icon = SIcons.shield, tone = StatusTone.POSITIVE,
                )
            }
        }
        item {
            InfoNote(
                "Бесплатная отмена — не позже чем за ${Format.count(rules.freeCancelHours, "час", "часа", "часов")} до начала. " +
                    "Приход отмечается на месте: геопозиция в радиусе ${rules.checkinRadiusM}${Format.NBSP}м или код от работодателя.",
            )
        }
        if (error != null) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(SIcons.warning, null, tint = Theme.colors.onGround, modifier = Modifier.size(15.dp))
                    SText(error, TextRole.CAPTION, color = Theme.colors.onGround)
                }
            }
        }
    }
}

@Composable
private fun DetailActionBar(model: ShiftDetailModel, state: MainTabsState) {
    val bookability = model.bookability ?: return
    val shift = model.shift ?: return
    val router = state.router
    BottomActionBar {
        when (bookability) {
            Bookability.Available -> AsyncButton(
                "Записаться · ${Format.money(shift.pay)}",
                action = {
                    val booking = model.book()
                    if (booking != null) {
                        state.feed.replace(booking.shift)
                        router.bookingsVersion += 1
                    }
                },
                kind = ButtonKind.PINK,
                modifier = Modifier.fillMaxWidth(),
            )
            is Bookability.AlreadyBooked -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                StatusBadge(bookability.record.status)
                Spacer(Modifier.weight(1f))
                SmenaButton("Мои смены", onClick = { router.selection = MainTab.BOOKINGS }, kind = ButtonKind.PAPER, compact = true)
            }
            else -> {
                bookability.message?.let { message ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(SIcons.info, null, tint = Theme.colors.onGround, modifier = Modifier.size(18.dp))
                        SText(message, TextRole.CALLOUT, color = Theme.colors.onGround)
                    }
                }
                if (bookability is Bookability.Overlaps) {
                    SmenaButton("Открыть «Мои смены»", onClick = { router.selection = MainTab.BOOKINGS }, kind = ButtonKind.PAPER,
                        modifier = Modifier.fillMaxWidth())
                }
                if (bookability is Bookability.TaxRequired) {
                    SmenaButton("Подтвердить статус в профиле", onClick = { router.selection = MainTab.PROFILE }, kind = ButtonKind.PINK,
                        modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Чек смены: дата, время, часы, места, компания и итог. */
@Composable
fun ShiftReceipt(shift: Shift, now: Instant, showsCode: Boolean = false) {
    ReceiptCard {
        ReceiptTitle("Смена №${shift.id}")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
            CategoryIcon(shift.category, 48.dp)
            androidx.compose.foundation.layout.Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SText(shift.title, TextRole.HEADLINE, color = Theme.colors.ink, modifier = Modifier.semanticsHeading())
                SText("${shift.categoryTitle} · ${shift.city}", TextRole.CAPTION, color = Theme.colors.inkSoft)
            }
        }
        DashedDivider()
        LeaderRow("Дата", Format.day(shift.startsAt, now), icon = SIcons.calendar)
        LeaderRow("Время", "${Format.time(shift.startsAt)}–${Format.time(shift.endsAt)}", icon = SIcons.clock)
        LeaderRow("Длительность", Format.hours(shift.hours), icon = SIcons.hourglass)
        LeaderRow("В час", Format.money(shift.hourlyPay), icon = SIcons.speed)
        LeaderRow("Свободно мест", "${shift.freeSlots} из${Format.NBSP}${shift.slots}", icon = SIcons.people)
        shift.employer?.let { employer ->
            LeaderRow("Компания", employer.name, icon = SIcons.company)
            LeaderRow("Рейтинг", Format.rating(employer.rating, employer.ratingCount), icon = SIcons.star)
        }
        val code = shift.checkinCode
        if (showsCode && code != null) {
            LeaderRow("Код прихода", icon = SIcons.number) { MarkedText(code, TextRole.BODY_BOLD) }
        }
        DoubleRule()
        ReceiptTotal("Оплата за смену", Format.money(shift.pay))
        if (shift.funded) GuaranteedBadge()
        SText(
            if (shift.funded) "Время московское · оплата уже внесена и придёт по СБП после смены"
            else "Время московское · выплата по СБП после подтверждения смены",
            TextRole.CAPTION, color = Theme.colors.inkSoft,
        )
    }
}

/** Адрес на карте и кнопка маршрута (Яндекс Карты или приложение карт телефона). */
@Composable
private fun ShiftMapCard(shift: Shift) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    PaperCard {
        CardSectionTitle("Адрес")
        SelectionContainer { SText("${shift.city}, ${shift.address}", TextRole.BODY, color = Theme.colors.ink) }
        PinMap(shift.lat, shift.lon, description = "Карта: ${shift.address}", zoom = 16.0)
        Box {
            SmenaButton("Маршрут", onClick = { menu = true }, kind = ButtonKind.OUTLINE, icon = SIcons.route, modifier = Modifier.fillMaxWidth())
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = Theme.colors.paper) {
                DropdownMenuItem(
                    text = { SText("Яндекс Карты", TextRole.BODY, color = Theme.colors.ink) },
                    onClick = {
                        menu = false
                        Dial.open(context, Intent(Intent.ACTION_VIEW,
                            Uri.parse("https://yandex.ru/maps/?rtext=~${shift.lat},${shift.lon}&rtt=auto")))
                    },
                )
                DropdownMenuItem(
                    text = { SText("Другое приложение карт", TextRole.BODY, color = Theme.colors.ink) },
                    onClick = {
                        menu = false
                        val label = Uri.encode(shift.title)
                        val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:${shift.lat},${shift.lon}?q=${shift.lat},${shift.lon}($label)"))
                        if (!Dial.open(context, Intent.createChooser(geo, "Маршрут"))) {
                            Dial.open(context, Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://www.openstreetmap.org/?mlat=${shift.lat}&mlon=${shift.lon}#map=17/${shift.lat}/${shift.lon}")))
                        }
                    },
                )
            }
        }
    }
}
