package com.getquick.posnative.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.getquick.posnative.ui.checkout.CheckoutScreen
import com.getquick.posnative.ui.enroll.EnrollScreen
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
    const val ENROLL   = "enroll/{keyfob}"

    fun enroll(keyfob: String) = "enroll/$keyfob"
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
            // Set by the enroll screen when a band is registered from the park flow,
            // so POS parks the ticket for the freshly-enrolled customer.
            val enrolledKeyfob by entry.savedStateHandle
                .getStateFlow<String?>(KEY_ENROLLED, null)
                .collectAsStateWithLifecycle()

            PosScreen(
                onCheckout     = { if (entry.resumed) nav.navigate(Routes.CHECKOUT) },
                onOpenSettings = { if (entry.resumed) nav.navigate(Routes.SETTINGS) },
                onOpenHistory  = { if (entry.resumed) nav.navigate(Routes.HISTORY) },
                onOpenTickets  = { if (entry.resumed) nav.navigate(Routes.TICKETS) },
                onOpenTopUp    = { if (entry.resumed) nav.navigate(Routes.TOPUP) },
                onSignedOut    = {
                    nav.navigate(Routes.LOGIN) { popUpTo(Routes.POS) { inclusive = true } }
                },
                onEnroll       = { keyfob -> if (entry.resumed) nav.navigate(Routes.enroll(keyfob)) },
                enrolledKeyfob = enrolledKeyfob,
                onEnrolledHandled = { entry.savedStateHandle[KEY_ENROLLED] = null },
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
            // Set by the enroll screen on its way out, so top-up reloads the freshly-bound wristband.
            val enrolledKeyfob by entry.savedStateHandle
                .getStateFlow<String?>(KEY_ENROLLED, null)
                .collectAsStateWithLifecycle()

            TopUpScreen(
                onBack = { if (entry.resumed) nav.popBackStack() },
                onEnroll = { keyfob -> if (entry.resumed) nav.navigate(Routes.enroll(keyfob)) },
                enrolledKeyfob = enrolledKeyfob,
                onEnrolledHandled = { entry.savedStateHandle[KEY_ENROLLED] = null },
            )
        }

        composable(
            Routes.ENROLL,
            arguments = listOf(navArgument("keyfob") { type = NavType.StringType }),
        ) { entry ->
            val keyfob = entry.arguments?.getString("keyfob").orEmpty()
            EnrollScreen(
                keyfob = keyfob,
                onBack = { if (entry.resumed) nav.popBackStack() },
                onEnrolled = {
                    nav.previousBackStackEntry?.savedStateHandle?.set(KEY_ENROLLED, keyfob)
                    nav.popBackStack()
                },
            )
        }
    }
}

private const val KEY_ENROLLED = "enrolled_keyfob"

/**
 * True only while this destination is the current, fully-resumed one. Guarding nav
 * actions with this drops the duplicate events a fast double-tap fires — which would
 * otherwise pop past the start destination and leave a blank NavHost.
 */
private val NavBackStackEntry.resumed: Boolean
    get() = lifecycle.currentState == Lifecycle.State.RESUMED
