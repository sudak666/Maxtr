package ua.rytm.app.navigation

import androidx.compose.ui.graphics.vector.ImageVector
import ua.rytm.app.R
import ua.rytm.app.ui.icons.RytmIcons
import ua.rytm.app.ui.icons.AccountBalanceWallet
import ua.rytm.app.ui.icons.BarChart
import ua.rytm.app.ui.icons.CalendarMonth
import ua.rytm.app.ui.icons.RequestQuote
import ua.rytm.app.ui.icons.Settings

/**
 * Top-level destinations. [inBar] ones are the bottom capsule's tabs; Settings
 * is not (design audit 2026-11-26): it is opened rarely and is reached from the
 * profile avatar, as in monobank/Revolut, so its slot went to Analytics.
 */
enum class RytmDestination(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
    val inBar: Boolean = true,
) {
    Finance(route = "finance", labelRes = R.string.nav_finance, icon = RytmIcons.AccountBalanceWallet),
    Analytics(route = "analytics", labelRes = R.string.nav_analytics, icon = RytmIcons.BarChart),
    Shifts(route = "shifts", labelRes = R.string.nav_shifts, icon = RytmIcons.CalendarMonth),
    Debt(route = "debt", labelRes = R.string.nav_debt, icon = RytmIcons.RequestQuote),
    Settings(route = "settings", labelRes = R.string.nav_settings, icon = RytmIcons.Settings, inBar = false),
    ;

    companion object {
        val bar: List<RytmDestination> = entries.filter { it.inBar }

        /** The bar's tabs; «Зміни» only for someone who works shifts (Rytm 3.0 step 7). */
        fun bar(showShifts: Boolean): List<RytmDestination> = if (showShifts) bar else bar - Shifts
    }
}

/**
 * Screens one level below a tab. Their routes start with the parent tab's
 * route, so the rail keeps the parent selected and the bottom capsule knows
 * to step aside (a detail screen has its own «Назад» and no tab "+").
 */
object FinanceRoutes {
    const val CAPITAL = "finance/capital"
    const val FORECAST = "finance/forecast"
}

/** True for a route below a tab, e.g. "finance/capital". */
fun isDetailRoute(route: String?): Boolean = route != null && '/' in route

/** Routes with their own «Назад», where the tab capsule and its "+" step aside. */
fun hidesTabBar(route: String?): Boolean = isDetailRoute(route) || route == RytmDestination.Settings.route

/** True when [route] is [destination] itself or a screen below it. */
fun RytmDestination.owns(route: String?): Boolean =
    route == this.route || route?.startsWith(this.route + "/") == true
