package com.getquick.posnative.ui.nav

import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.getquick.posnative.ui.checkout.CheckoutScreen
import com.getquick.posnative.ui.history.HistoryScreen
import com.getquick.posnative.ui.login.LoginScreen
import com.getquick.posnative.ui.pos.PosScreen
import com.getquick.posnative.ui.settings.SettingsScreen
import com.getquick.posnative.ui.splash.SplashScreen
import com.getquick.posnative.ui.tickets.TicketsScreen
import com.getquick.posnative.ui.topup.TopUpScreen

object Routes {
    const val SPLASH   = "splash"
    const val LOGIN    = "login"
    const val POS      = "pos"
    const val CHECKOUT = "checkout"
    const val SETTINGS = "settings"
    const val HISTORY  = "history"
    const val TICKETS  = "tickets"
    const val TOPUP    = "topup"
}

@Composable
fun AppNav() {
    val nav = rememberNavController()

    NavHost(navController = nav, startDestination = Routes.SPLASH) {

        composable(Routes.SPLASH) {
            SplashScreen(
                onAuthenticated = {
                    nav.navigate(Routes.POS) { popUpTo(Routes.SPLASH) { inclusive = true } }
                },
                onNotAuthenticated = {
                    nav.navigate(Routes.LOGIN) { popUpTo(Routes.SPLASH) { inclusive = true } }
                },
            )
        }

        composable(Routes.LOGIN) { entry ->
            LoginScreen(
                onSignedIn = {
                    nav.navigate(Routes.POS) { popUpTo(Routes.LOGIN) { inclusive = true } }
                },
                onOpenSettings = { if (entry.resumed) nav.navigate(Routes.SETTINGS) },
            )
        }

        composable(Routes.POS) { entry ->
            PosScreen(
                onCheckout     = { if (entry.resumed) nav.navigate(Routes.CHECKOUT) },
                onOpenSettings = { if (entry.resumed) nav.navigate(Routes.SETTINGS) },
                onOpenHistory  = { if (entry.resumed) nav.navigate(Routes.HISTORY) },
                onOpenTickets  = { if (entry.resumed) nav.navigate(Routes.TICKETS) },
                onOpenTopUp    = { if (entry.resumed) nav.navigate(Routes.TOPUP) },
                onSignedOut    = {
                    nav.navigate(Routes.LOGIN) { popUpTo(Routes.POS) { inclusive = true } }
                },
            )
        }

        composable(Routes.CHECKOUT) { entry ->
            CheckoutScreen(
                onCancel = { if (entry.resumed) nav.popBackStack() },
                onCompleted = {
                    nav.navigate(Routes.POS) { popUpTo(Routes.POS) { inclusive = true } }
                },
            )
        }

        composable(Routes.SETTINGS) { entry ->
            SettingsScreen(onBack = { if (entry.resumed) nav.popBackStack() })
        }

        composable(Routes.HISTORY) { entry ->
            HistoryScreen(onBack = { if (entry.resumed) nav.popBackStack() })
        }

        composable(Routes.TICKETS) { entry ->
            TicketsScreen(
                onBack = { if (entry.resumed) nav.popBackStack() },
                onResumed = {
                    nav.navigate(Routes.POS) { popUpTo(Routes.POS) { inclusive = true } }
                },
            )
        }

        composable(Routes.TOPUP) { entry ->
            TopUpScreen(onBack = { if (entry.resumed) nav.popBackStack() })
        }
    }
}

/**
 * True only while this destination is the current, fully-resumed one. Guarding nav
 * actions with this drops the duplicate events a fast double-tap fires — which would
 * otherwise pop past the start destination and leave a blank NavHost.
 */
private val NavBackStackEntry.resumed: Boolean
    get() = lifecycle.currentState == Lifecycle.State.RESUMED
