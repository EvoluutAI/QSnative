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
import com.getquick.posnative.ui.park.ParkScreen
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
    const val PARK     = "park"
    const val TOPUP    = "topup"                        // no-arg navigate target (tap-to-scan)
    const val TOPUP_ROUTE = "topup?tagUid={tagUid}"     // pattern; tagUid preloads a tag's ledger
    const val ENROLL   = "enroll/{tagUid}"

    fun enroll(tagUid: String) = "enroll/$tagUid"
    fun topup(tagUid: String) = "topup?tagUid=$tagUid"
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
                onPark         = { if (entry.resumed) nav.navigate(Routes.PARK) },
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
            // Set by the enroll screen on its way out, so checkout reloads the freshly-bound tag.
            val enrolledTagUid by entry.savedStateHandle
                .getStateFlow<String?>(KEY_ENROLLED, null)
                .collectAsStateWithLifecycle()

            CheckoutScreen(
                onCancel = { if (entry.resumed) nav.popBackStack() },
                onCompleted = {
                    nav.navigate(Routes.POS) { popUpTo(Routes.POS) { inclusive = true } }
                },
                onEnroll = { tagUid -> if (entry.resumed) nav.navigate(Routes.enroll(tagUid)) },
                enrolledTagUid = enrolledTagUid,
                onEnrolledHandled = { entry.savedStateHandle[KEY_ENROLLED] = null },
            )
        }

        composable(Routes.PARK) { entry ->
            // Both paths return to the existing POS. On success the cart is already cleared
            // (ParkVm signals PosVm via ParkResultBridge); on cancel the cart stays intact.
            ParkScreen(
                onDone   = { if (entry.resumed) nav.popBackStack() },
                onCancel = { if (entry.resumed) nav.popBackStack() },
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
                // Open the tag's itemized ledger (reuses the Top-up view); settle = Add Credit.
                onOpenTicket = { tagUid -> if (entry.resumed) nav.navigate(Routes.topup(tagUid)) },
            )
        }

        composable(
            Routes.TOPUP_ROUTE,
            arguments = listOf(navArgument("tagUid") {
                type = NavType.StringType; nullable = true; defaultValue = null
            }),
        ) { entry ->
            // Set by the enroll screen on its way out, so top-up reloads the freshly-bound tag.
            val enrolledTagUid by entry.savedStateHandle
                .getStateFlow<String?>(KEY_ENROLLED, null)
                .collectAsStateWithLifecycle()

            TopUpScreen(
                onBack = { if (entry.resumed) nav.popBackStack() },
                onEnroll = { tagUid -> if (entry.resumed) nav.navigate(Routes.enroll(tagUid)) },
                enrolledTagUid = enrolledTagUid,
                onEnrolledHandled = { entry.savedStateHandle[KEY_ENROLLED] = null },
                // When opened from an Open Ticket, jump straight to that tag's ledger.
                preloadTagUid = entry.arguments?.getString("tagUid"),
            )
        }

        composable(
            Routes.ENROLL,
            arguments = listOf(navArgument("tagUid") { type = NavType.StringType }),
        ) { entry ->
            val tagUid = entry.arguments?.getString("tagUid").orEmpty()
            EnrollScreen(
                tagUid = tagUid,
                onBack = { if (entry.resumed) nav.popBackStack() },
                onEnrolled = {
                    nav.previousBackStackEntry?.savedStateHandle?.set(KEY_ENROLLED, tagUid)
                    nav.popBackStack()
                },
            )
        }
    }
}

private const val KEY_ENROLLED = "enrolled_tag_uid"

/**
 * True only while this destination is the current, fully-resumed one. Guarding nav
 * actions with this drops the duplicate events a fast double-tap fires — which would
 * otherwise pop past the start destination and leave a blank NavHost.
 */
private val NavBackStackEntry.resumed: Boolean
    get() = lifecycle.currentState == Lifecycle.State.RESUMED
