package ru.nasmenu.app.ui.design

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ListAlt
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Bed
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Construction
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.CurrencyRuble
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.EventBusy
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PedalBike
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SportsScore
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material.icons.filled.TheaterComedy
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material.icons.filled.Work
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.ui.graphics.vector.ImageVector
import ru.nasmenu.core.domain.CategoryIcon
import ru.nasmenu.core.domain.CategoryStyle

/** SF Symbols из iOS-версии → ближайшие значки Material. */
object SIcons {
    val back = Icons.AutoMirrored.Filled.ArrowBack
    val server = Icons.Filled.Dns
    val telegram = Icons.AutoMirrored.Filled.Send
    val warning = Icons.Filled.Warning
    val timer = Icons.Filled.Timer
    val clock = Icons.Filled.Schedule
    val pin = Icons.Filled.Place
    val calendar = Icons.Filled.CalendarToday
    val hourglass = Icons.Filled.HourglassEmpty
    val speed = Icons.Filled.Speed
    val people = Icons.Filled.Group
    val company = Icons.Filled.Business
    val star = Icons.Filled.StarBorder
    val starFill = Icons.Filled.Star
    val number = Icons.Filled.Tag
    val info = Icons.Filled.Info
    val route = Icons.Filled.Directions
    val location = Icons.Filled.MyLocation
    val scope = Icons.Filled.GpsFixed
    val finish = Icons.Filled.SportsScore
    val flag = Icons.Filled.Flag
    val phone = Icons.Filled.Phone
    val mail = Icons.Filled.Email
    val key = Icons.Filled.Key
    val link = Icons.Filled.Link
    val close = Icons.Filled.Close
    val verified = Icons.Filled.Verified
    val noShow = Icons.Filled.PersonOff
    val demo = Icons.Filled.TheaterComedy
    val logout = Icons.AutoMirrored.Filled.Logout
    val trash = Icons.Filled.Delete
    val lock = Icons.Filled.Lock
    val errorCircle = Icons.Filled.Error
    val success = Icons.Filled.CheckCircle
    val checkOutline = Icons.Outlined.CheckCircle
    val offline = Icons.Filled.WifiOff
    val noShifts = Icons.Filled.EventBusy
    val addEvent = Icons.Filled.EventAvailable
    val person = Icons.Filled.Person
    val document = Icons.Filled.Description
    val bank = Icons.Filled.AccountBalance
    /** Безопасная сделка: «Оплата гарантирована». */
    val shield = Icons.Filled.VerifiedUser
    val dispute = Icons.Filled.Gavel
    val card = Icons.Filled.CreditCard
    val listNumber = Icons.Filled.FormatListNumbered
    val ruble = Icons.Filled.CurrencyRuble
    val plus = Icons.Filled.Add
    val cancelShift = Icons.Filled.Cancel
    val chart = Icons.Filled.BarChart
    val unfold = Icons.Filled.UnfoldMore
    /** Поддержка и обращения. */
    val support = Icons.Filled.SupportAgent
    val bell = Icons.Filled.Notifications

    // Вкладки
    val tabFeed = Icons.AutoMirrored.Filled.ListAlt
    val tabBookings = Icons.Filled.Checklist
    val tabWallet = Icons.Filled.AccountBalanceWallet
    val tabEmployer = Icons.Filled.CalendarMonth
    val tabAdmin = Icons.Filled.Shield
    val tabProfile = Icons.Filled.AccountCircle

    fun category(code: String): ImageVector = when (CategoryStyle.icon(code)) {
        CategoryIcon.WAREHOUSE -> Icons.Filled.Inventory2
        CategoryIcon.HOSPITALITY -> Icons.Filled.Bed
        CategoryIcon.FOOD -> Icons.Filled.Restaurant
        CategoryIcon.CLEANING -> Icons.Filled.CleaningServices
        CategoryIcon.RETAIL -> Icons.Filled.ShoppingCart
        CategoryIcon.AGRO -> Icons.Filled.Eco
        CategoryIcon.CONSTRUCTION -> Icons.Filled.Construction
        CategoryIcon.PROMO -> Icons.Filled.Campaign
        CategoryIcon.DELIVERY -> Icons.Filled.PedalBike
        CategoryIcon.OTHER -> Icons.Filled.Work
    }
}
