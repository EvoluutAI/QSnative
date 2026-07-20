package com.getquick.posnative

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.getquick.posnative.ui.common.ConnectionBanner
import com.getquick.posnative.ui.nav.AppNav
import com.getquick.posnative.ui.theme.GetQuickTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // System splash — appears the moment the icon is tapped, before our process is ready.
        // We let it dismiss as soon as Compose paints its first frame.
        val splash = installSplashScreen()

        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            GetQuickTheme {
                val focusManager = LocalFocusManager.current
                // Surface paints the full screen (incl. behind the system bars) so those
                // strips have a solid background; the inner Box insets the app content
                // below the status bar and above the navigation bar.
                Surface(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .statusBarsPadding()
                            // Inset above the nav bar AND above the soft keyboard when it opens
                            // (union = max of each edge), so input fields are never covered.
                            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
                    ) {
                        // App-wide "you're offline" strip — collapses to zero height when connected,
                        // so it never shifts layout while online. Sits just below the status bar.
                        ConnectionBanner()
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                // Tap on empty space clears focus, which hides the keyboard. On the
                                // inner content box so banner taps (retry) aren't swallowed. Taps
                                // consumed by inputs/buttons never reach here.
                                .pointerInput(Unit) {
                                    detectTapGestures(onTap = { focusManager.clearFocus() })
                                }
                        ) {
                            AppNav()
                        }
                    }
                }
            }
        }
    }
}
