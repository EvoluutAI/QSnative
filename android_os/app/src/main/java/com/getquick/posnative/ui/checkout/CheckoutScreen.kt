package com.getquick.posnative.ui.checkout

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Contactless
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.getquick.posnative.nfc.NfcReaderEffect
import com.getquick.posnative.nfc.NfcState
import com.getquick.posnative.nfc.nfcState
import com.getquick.posnative.sl
import com.getquick.posnative.ui.theme.Bad
import com.getquick.posnative.ui.theme.Warn
import com.getquick.posnative.ui.theme.Good
import com.getquick.posnative.ui.theme.Ink
import com.getquick.posnative.ui.theme.Ink3
import com.getquick.posnative.ui.theme.Mute
import com.getquick.posnative.ui.theme.Mute2
import com.getquick.posnative.ui.theme.Paper
import com.getquick.posnative.ui.theme.PaperSurf
import com.getquick.posnative.ui.theme.Primary
import com.getquick.posnative.ui.theme.PrimaryWash
import com.getquick.posnative.util.formatMoney
import com.getquick.posnative.util.formatMoneyWithCode

@Composable
fun CheckoutScreen(
    onCancel: () -> Unit,
    onCompleted: () -> Unit,
) {
    val ctx = LocalContext.current
    val vm: CheckoutVm = viewModel(factory = CheckoutVm.Factory(ctx, ctx.sl))
    val ui by vm.ui.collectAsStateWithLifecycle()
    val currency by ctx.sl.session.currencyFlow.collectAsState(initial = "USD")

    if (ui.completed) {
        ReceiptScreen(
            totalCents = ui.totalCents,
            method = ui.method,
            changeCents = if (ui.method == PayMethod.CASH) ui.changeCents else 0,
            wristbandBalanceAfterCents = ui.wristbandBalanceAfterCents,
            pointsAppliedCents = ui.pointsAppliedCents,
            pointsBalanceAfter = ui.pointsBalanceAfter,
            didSync = ui.didSync,
            currency = currency,
            onDone = onCompleted,
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Paper)
    ) {
        // Top bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(PaperSurf)
                .padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onCancel,
                modifier = Modifier.clip(CircleShape).background(Color(0xFFD5DEE8)),
            ) {
                Icon(Icons.Outlined.ArrowBack, contentDescription = "Back", tint = Ink)
            }
            Spacer(Modifier.weight(1f))
            Text("Checkout", color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                modifier = Modifier.padding(end = 12.dp))
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp)
        ) {
            // Total panel
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 14.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Ink)
                    .padding(20.dp),
            ) {
                Column {
                    Text(
                        "Amount due",
                        color = Color(0xFF94A3B8),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        style = androidx.compose.ui.text.TextStyle(letterSpacing = 1.5.sp),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        ui.remainderCents.formatMoneyWithCode(currency),
                        color = Color.White,
                        fontSize = 38.sp,
                        fontWeight = FontWeight.Black,
                        style = androidx.compose.ui.text.TextStyle(letterSpacing = (-0.6).sp),
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${ui.cart.size} item${if (ui.cart.size == 1) "" else "s"} · ${ui.cart.sumOf { it.qty }} units",
                        color = Color(0xFFCBD5E1),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    if (ui.pointsToApply > 0) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${ui.pointsToApply} pts applied · −${ui.pointsDiscountCents.formatMoneyWithCode(currency)} " +
                                "of ${ui.totalCents.formatMoneyWithCode(currency)}",
                            color = Color(0xFFFCD34D), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            // Tap (RFID/NFC) is the only payment method.
            TapPanel(
                scannedKeyfob = ui.scannedKeyfob,
                balanceCents = ui.keyfobBalanceCents,
                looking = ui.lookingBalance,
                sufficient = !ui.willRunTab,
                totalCents = ui.totalCents,
                currency = currency,
                onScanned = vm::onKeyfobScanned,
                onRescan = vm::clearKeyfob,
            )

            // Pay with points — only when a wristband with usable points is on the reader.
            if (ui.rfidReady && ui.maxApplicablePoints > 0) {
                Spacer(Modifier.height(12.dp))
                PointsApplyPanel(
                    pointsBalance = ui.pointsBalance,
                    applied = ui.pointsToApply,
                    valueCents = ui.pointsDiscountCents,
                    maxValueCents = ui.maxApplicablePoints * ui.centsPerPoint,
                    currency = currency,
                    onToggle = vm::toggleMaxPoints,
                )
            }

            ui.error?.let {
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFFFEE2E2))
                        .padding(12.dp),
                ) {
                    Text(it, color = Bad, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                }
            }

            Spacer(Modifier.weight(1f))

            // Complete sale (tap only)
            val canComplete = !ui.processing && ui.rfidReady
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 20.dp)
                    .height(56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (canComplete) Primary else Mute2)
                    .clickable(enabled = canComplete, onClick = vm::complete),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    when {
                        ui.processing        -> "Processing…"
                        ui.remainderCents == 0 -> "Pay with Points · ${ui.pointsToApply} pts"
                        ui.willRunTab        -> "Charge to Tab · ${ui.remainderCents.formatMoneyWithCode(currency)}"
                        else                 -> "Charge Wristband · ${ui.remainderCents.formatMoneyWithCode(currency)}"
                    },
                    color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                )
            }
        }
    }
}

@Composable
private fun PointsApplyPanel(
    pointsBalance: Int,
    applied: Int,
    valueCents: Int,
    maxValueCents: Int,
    currency: String,
    onToggle: () -> Unit,
) {
    val on = applied > 0
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(if (on) Color(0xFFFEF3C7) else PaperSurf)
            .border(1.dp, if (on) Color(0xFFF59E0B) else Color(0xFFE2E8F0), RoundedCornerShape(14.dp))
            .clickable(onClick = onToggle)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Pay with points", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(2.dp))
            Text(
                if (on) "$applied pts applied · −${valueCents.formatMoneyWithCode(currency)}"
                else "$pointsBalance pts available · up to ${maxValueCents.formatMoneyWithCode(currency)}",
                color = Mute, fontSize = 12.sp,
            )
        }
        Box(
            modifier = Modifier.clip(RoundedCornerShape(999.dp))
                .background(if (on) Bad else Good).padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Text(if (on) "Remove" else "Use max", color = Color.White,
                fontWeight = FontWeight.Bold, fontSize = 13.sp)
        }
    }
}

@Composable
private fun TapPanel(
    scannedKeyfob: String?,
    balanceCents: Int?,
    looking: Boolean,
    sufficient: Boolean,
    totalCents: Int,
    currency: String,
    onScanned: (String) -> Unit,
    onRescan: () -> Unit,
) {
    val ctx = LocalContext.current
    val state = nfcState(ctx)

    // Arm the reader only while this panel is shown and no wristband is captured yet.
    NfcReaderEffect(active = state == NfcState.READY && scannedKeyfob == null, onTag = onScanned)

    val loaded = scannedKeyfob != null && !looking && balanceCents != null
    val bg = when {
        loaded && sufficient  -> Color(0xFFD1FAE5)   // green
        loaded && !sufficient -> Color(0xFFFEE2E2)   // red
        else                  -> PrimaryWash
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.Contactless,
            contentDescription = null,
            tint = when {
                loaded && sufficient  -> Good
                loaded && !sufficient -> Bad
                else                  -> Primary
            },
            modifier = Modifier.size(32.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            when {
                scannedKeyfob != null && looking -> {
                    Text("Wristband $scannedKeyfob", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(color = Primary, strokeWidth = 2.dp,
                            modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Checking balance…", color = Ink3, fontSize = 12.sp)
                    }
                }
                loaded -> {
                    val owing = balanceCents!! < 0
                    Text(
                        if (owing) "Outstanding ${(-balanceCents).formatMoneyWithCode(currency)}"
                        else "Balance ${balanceCents.formatMoneyWithCode(currency)}",
                        color = if (owing) Bad else Ink, fontSize = 16.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(2.dp))
                    // A short balance is no longer a decline — it runs a tab (server-capped).
                    val newOutstanding = totalCents - balanceCents
                    Text(
                        if (sufficient) "Wristband $scannedKeyfob · covers ${totalCents.formatMoney()}"
                        else "Wristband $scannedKeyfob · runs a tab → owes ${newOutstanding.formatMoney()}",
                        color = if (sufficient) Good else Warn, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    )
                }
                state == NfcState.READY -> {
                    Text("Tap RFID wristband", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    Text("Hold the wristband to the back of the device…", color = Ink3, fontSize = 12.sp)
                }
                state == NfcState.DISABLED -> {
                    Text("NFC is off", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    Text("Enable NFC in system settings to tap wristbands.", color = Ink3, fontSize = 12.sp)
                }
                else -> {
                    Text("No NFC on this device", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    Text("This device can't read RFID wristbands.", color = Ink3, fontSize = 12.sp)
                }
            }
        }
        if (scannedKeyfob != null) {
            Text(
                "Rescan",
                color = Primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onRescan)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun ReceiptScreen(
    totalCents: Int,
    method: PayMethod,
    changeCents: Int,
    wristbandBalanceAfterCents: Int?,
    pointsAppliedCents: Int = 0,
    pointsBalanceAfter: Int? = null,
    didSync: Boolean,
    currency: String,
    onDone: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Paper)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(40.dp))
        Box(
            modifier = Modifier
                .size(96.dp)
                .clip(CircleShape)
                .background(Color(0xFFD1FAE5)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = Good,
                modifier = Modifier.size(56.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
        Text("Sale Complete", color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(6.dp))
        Text(
            totalCents.formatMoneyWithCode(currency),
            color = Primary,
            fontSize = 42.sp,
            fontWeight = FontWeight.Black,
            style = androidx.compose.ui.text.TextStyle(letterSpacing = (-0.5).sp),
        )
        Spacer(Modifier.height(8.dp))
        Text(
            when (method) {
                PayMethod.CASH -> "Cash · Change ${changeCents.formatMoney()}"
                PayMethod.TAP_TO_PAY -> when {
                    wristbandBalanceAfterCents == null -> "RFID Wristband"
                    wristbandBalanceAfterCents < 0     -> "RFID Wristband · Outstanding ${(-wristbandBalanceAfterCents).formatMoneyWithCode(currency)}"
                    else                          -> "RFID Wristband · Balance ${wristbandBalanceAfterCents.formatMoneyWithCode(currency)}"
                }
            },
            color = Mute,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        if (pointsAppliedCents > 0) {
            Spacer(Modifier.height(4.dp))
            Text(
                "Points paid ${pointsAppliedCents.formatMoneyWithCode(currency)}" +
                    (pointsBalanceAfter?.let { " · $it pts left" } ?: ""),
                color = Color(0xFFB45309), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (didSync) "✓ Synced to backend" else "⏳ Saved locally · will sync next try",
            color = if (didSync) Good else Mute,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
        )

        Spacer(Modifier.weight(1f))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Ink)
                .clickable(onClick = onDone),
            contentAlignment = Alignment.Center,
        ) {
            Text("Start New Sale", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }
}
