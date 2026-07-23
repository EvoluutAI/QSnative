package com.getquick.posnative.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.getquick.posnative.sl
import com.getquick.posnative.ui.theme.Warn

/**
 * App-wide connectivity strip. Renders only when the POS backend is unreachable, so staff know to
 * reconnect BEFORE they try a server-only action (charging a tag, adding credit or points, paying
 * with coins). It lives once at the app shell (above the NavHost) so it shows on every screen, and
 * collapses to zero height when online. Tap = retry the connection now.
 *
 * Copy is deliberately plain — no "server"/"sync"/"backend" jargon; it uses the same words as the
 * buttons it guards ("add credit", "points", "coins"), matching the app's "⚠ + tinted wash" idiom.
 */
@Composable
fun ConnectionBanner() {
    val ctx = LocalContext.current
    val offline by ctx.sl.syncManager.offline.collectAsStateWithLifecycle()

    AnimatedVisibility(
        visible = offline,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFFFEF3C7))            // light-amber wash — a warning, not a hard error
                .clickable { ctx.sl.syncManager.pokeNow() }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "⚠  No connection. Please reconnect — you can't charge tags, add credit or points, " +
                    "or pay with coins right now.",
                color = Warn, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
            )
        }
    }
}
