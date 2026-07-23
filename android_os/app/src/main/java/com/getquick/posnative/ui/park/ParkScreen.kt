package com.getquick.posnative.ui.park

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Contactless
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.getquick.posnative.nfc.NfcReaderEffect
import com.getquick.posnative.nfc.NfcState
import com.getquick.posnative.nfc.nfcState
import com.getquick.posnative.sl
import com.getquick.posnative.ui.pos.CartLine
import com.getquick.posnative.ui.theme.Bad
import com.getquick.posnative.ui.theme.Good
import com.getquick.posnative.ui.theme.Ink
import com.getquick.posnative.ui.theme.Ink2
import com.getquick.posnative.ui.theme.Ink3
import com.getquick.posnative.ui.theme.Mute
import com.getquick.posnative.ui.theme.Mute2
import com.getquick.posnative.ui.theme.Paper
import com.getquick.posnative.ui.theme.PaperSurf
import com.getquick.posnative.ui.theme.Primary
import com.getquick.posnative.ui.theme.PrimaryWash
import com.getquick.posnative.ui.theme.Warn
import com.getquick.posnative.util.formatMoney
import com.getquick.posnative.util.formatMoneyWithCode

@Composable
fun ParkScreen(
    onDone: () -> Unit,      // success → back to POS (cart already cleared via ParkResultBridge)
    onCancel: () -> Unit,    // back to POS with the cart intact
) {
    val ctx = LocalContext.current
    val vm: ParkVm = viewModel(factory = ParkVm.Factory(ctx, ctx.sl))
    val ui by vm.ui.collectAsStateWithLifecycle()
    val currency by ctx.sl.session.currencyFlow.collectAsState(initial = "USD")
    // Taking coins is a live call — block it (and show why) while the backend is unreachable.
    val offline by ctx.sl.syncManager.offline.collectAsStateWithLifecycle()

    // Arm the reader only while awaiting a tap (no tag captured, not finished).
    val nfc = nfcState(ctx)
    NfcReaderEffect(
        active = nfc == NfcState.READY && ui.scannedTagUid == null && !ui.done,
        onTag = vm::onTagScanned,
    )

    if (ui.done) {
        ParkSuccess(ui = ui, currency = currency, onDone = onDone)
        return
    }

    Column(modifier = Modifier.fillMaxSize().background(Paper)) {
        // Top bar
        Row(
            modifier = Modifier.fillMaxWidth().background(PaperSurf)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onCancel,
                modifier = Modifier.clip(CircleShape).background(Color(0xFFD5DEE8)),
            ) {
                Icon(Icons.Outlined.ArrowBack, contentDescription = "Cancel", tint = Ink)
            }
            Spacer(Modifier.weight(1f))
            Text("Park Ticket", color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                modifier = Modifier.padding(end = 12.dp))
        }

        Column(
            modifier = Modifier.fillMaxWidth().weight(1f)
                .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp),
        ) {
            // Order total panel
            Box(
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp)
                    .clip(RoundedCornerShape(16.dp)).background(Ink).padding(20.dp),
            ) {
                Column {
                    Text("Ticket total", color = Color(0xFF94A3B8), fontSize = 12.sp,
                        fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(4.dp))
                    Text(ui.totalCents.formatMoneyWithCode(currency), color = Color.White,
                        fontSize = 34.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(4.dp))
                    Text("${ui.cart.size} item${if (ui.cart.size == 1) "" else "s"} · " +
                        "${ui.cart.sumOf { it.qty }} units",
                        color = Color(0xFFCBD5E1), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }

            Spacer(Modifier.height(18.dp))

            when {
                ui.processing -> ProcessingPanel(scanned = ui.scannedTagUid != null)
                // Coins are a live call, so they follow the same block as the charge itself.
                ui.choosingCoins -> CoinsPanel(ui = ui, vm = vm, currency = currency,
                    enabled = !offline, offline = offline)
                ui.needsAssignment -> BlockPanel(
                    title = "Not Assigned",
                    body = "This tag has no customer profile, so it can't hold an open ticket. " +
                        "Assign or enroll the customer first (Top-up screen), then park.",
                    onRetry = vm::reset, onCancel = onCancel,
                )
                ui.overCap -> BlockPanel(
                    title = "Over the open-ticket cap",
                    body = capMessage(ui, currency),
                    onRetry = vm::reset, onCancel = onCancel,
                )
                ui.error != null -> BlockPanel(
                    title = "Couldn't park",
                    body = ui.error ?: "Something went wrong.",
                    onRetry = vm::reset, onCancel = onCancel,
                )
                else -> TapPrompt(nfc)
            }

            Spacer(Modifier.height(20.dp))
        }
    }
}

private fun capMessage(ui: ParkUi, currency: String): String {
    val owed = ui.outstandingCents.formatMoneyWithCode(currency)
    val cap = ui.tabLimitCents.formatMoneyWithCode(currency)
    val who = ui.customerName ?: "This customer"
    return "$who already owes $owed against the $cap cap, or this ticket would push them over it. " +
        "Take a payment (Add Credit) to settle below the cap before adding more — nothing was charged."
}

@Composable
private fun TapPrompt(nfc: NfcState) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(110.dp).clip(CircleShape).background(PrimaryWash),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.Contactless, contentDescription = null, tint = Primary,
                modifier = Modifier.size(56.dp))
        }
        Spacer(Modifier.height(20.dp))
        when (nfc) {
            NfcState.READY -> {
                Text("Tap the customer's tag", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("Their order will be added to their open ticket, up to the cap.",
                    color = Mute, fontSize = 13.sp, textAlign = TextAlign.Center)
            }
            NfcState.DISABLED -> {
                Text("NFC is off", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("Turn on NFC in system settings, then reopen this screen.",
                    color = Mute, fontSize = 13.sp, textAlign = TextAlign.Center)
            }
            NfcState.UNSUPPORTED -> {
                Text("No NFC on this device", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("This device can't read RFID tags.", color = Mute, fontSize = 13.sp)
            }
        }
    }
}

/**
 * The coin split for a park. With splitting off it is all-or-nothing: coins either cover the whole
 * ticket or nothing is parked against them. With splitting on, staff choose how many to put in —
 * capped at what the ticket needs and what the customer holds — and only the remainder is parked.
 */
@Composable
private fun CoinsPanel(ui: ParkUi, vm: ParkVm, currency: String, enabled: Boolean, offline: Boolean) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(PrimaryWash).padding(16.dp),
    ) {
        Text(ui.customerName ?: "Customer", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(2.dp))
        Text("${ui.pointsBalance} coins · this ticket takes ${ui.coinsForFullSale}",
            color = Ink3, fontSize = 13.sp)
        Spacer(Modifier.height(14.dp))

        if (!ui.coinsPartialEnabled) {
            if (!ui.coinsCoverSale) {
                Text("Not enough coins for the whole ticket — park it on the tag as usual.",
                    color = Ink3, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            } else {
                val on = ui.coinsApplied > 0
                Box(
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (on) Primary else Color.White)
                        .then(if (on) Modifier
                              else Modifier.border(1.5.dp, Primary, RoundedCornerShape(12.dp)))
                        .clickable(enabled = enabled) { if (on) vm.clearCoins() else vm.useAllCoins() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (on) "✓ Paying ${ui.coinsApplied} coins · tap to undo"
                        else "Pay with ${ui.coinsForFullSale} coins",
                        color = if (on) Color.White else Primary,
                        fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    )
                }
            }
        } else {
            OutlinedTextField(
                value = if (ui.coinsApplied > 0) ui.coinsApplied.toString() else "",
                // Whole coins only, and setCoins clamps to what the ticket can take, so a
                // fat-fingered count snaps back to the most this customer could put in.
                onValueChange = { vm.setCoins(it.filter(Char::isDigit).take(9).toIntOrNull() ?: 0) },
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled,
                placeholder = { Text("0", color = Mute2) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(12.dp), singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = PaperSurf, focusedContainerColor = PaperSurf),
            )
            Spacer(Modifier.height(4.dp))
            Text("Up to ${ui.maxCoins} coins on this ticket.", color = Mute, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CoinQuickButton(
                    label = "Use all · ${ui.maxCoins}",
                    selected = ui.coinsApplied > 0 && ui.coinsApplied == ui.maxCoins,
                    enabled = enabled, modifier = Modifier.weight(1f), onClick = vm::useAllCoins,
                )
                CoinQuickButton(
                    label = "No coins",
                    selected = ui.coinsApplied == 0,
                    enabled = enabled, modifier = Modifier.weight(1f), onClick = vm::clearCoins,
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        SplitRow("Ticket total", ui.totalCents.formatMoneyWithCode(currency), Ink)
        if (ui.coinsApplied > 0) {
            Spacer(Modifier.height(6.dp))
            SplitRow("${ui.coinsApplied} coins", "−${ui.coinsValueCents.formatMoneyWithCode(currency)}", Primary)
        }
        Spacer(Modifier.height(6.dp))
        SplitRow(if (ui.remainderCents > 0) "Onto the open ticket" else "Nothing left to park",
            ui.remainderCents.formatMoneyWithCode(currency), if (ui.remainderCents > 0) Bad else Good)
    }

    Spacer(Modifier.height(14.dp))
    if (offline) {
        Text("Offline — reconnect to park this ticket or pay with coins.",
            color = Warn, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp))
    }
    Box(
        modifier = Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp))
            .background(if (enabled) Primary else Mute2)
            .clickable(enabled = enabled, onClick = vm::confirmPark),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            when {
                ui.coinsApplied <= 0   -> "Park · ${ui.totalCents.formatMoneyWithCode(currency)}"
                ui.remainderCents == 0 -> "Pay with ${ui.coinsApplied} coins"
                else                   -> "Pay ${ui.coinsApplied} coins + park ${ui.remainderCents.formatMoneyWithCode(currency)}"
            },
            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp,
        )
    }
    Spacer(Modifier.height(10.dp))
    Box(modifier = Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center) {
        Text("Tap another tag", color = Mute, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
            modifier = Modifier.clickable(onClick = vm::reset).padding(8.dp))
    }
}

@Composable
private fun CoinQuickButton(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Primary else Color.White)
            .then(if (selected) Modifier
                  else Modifier.border(1.5.dp, Primary.copy(alpha = 0.45f), RoundedCornerShape(12.dp)))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (selected) Color.White else Primary,
            fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SplitRow(label: String, amount: String, amountColor: Color) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Ink2, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f))
        Text(amount, color = amountColor, fontSize = 16.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun ProcessingPanel(scanned: Boolean) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(color = Primary)
        Spacer(Modifier.height(16.dp))
        Text(if (scanned) "Parking ticket…" else "Reading tag…", color = Mute, fontSize = 14.sp)
    }
}

@Composable
private fun BlockPanel(title: String, body: String, onRetry: () -> Unit, onCancel: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(Color(0xFFFEE2E2)).padding(16.dp),
    ) {
        Text(title, color = Bad, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(body, color = Ink3, fontSize = 13.sp)
    }
    Spacer(Modifier.height(14.dp))
    Box(
        modifier = Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp))
            .background(Primary).clickable(onClick = onRetry),
        contentAlignment = Alignment.Center,
    ) {
        Text("Tap another tag", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
    Spacer(Modifier.height(10.dp))
    Box(
        modifier = Modifier.fillMaxWidth().height(48.dp), contentAlignment = Alignment.Center,
    ) {
        Text("Cancel", color = Mute, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
            modifier = Modifier.clickable(onClick = onCancel).padding(8.dp))
    }
}

@Composable
private fun ParkSuccess(ui: ParkUi, currency: String, onDone: () -> Unit) {
    val owing = ui.newBalanceCents < 0
    Column(
        modifier = Modifier.fillMaxSize().background(Paper)
            .verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(28.dp))
        Box(
            modifier = Modifier.size(88.dp).clip(CircleShape).background(Color(0xFFD1FAE5)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Good,
                modifier = Modifier.size(52.dp))
        }
        Spacer(Modifier.height(18.dp))
        // Coins that covered the lot leave nothing on the ticket, so calling it parked would mislead.
        Text(if (ui.chargedCents > 0) "Ticket Parked" else "Paid with Coins",
            color = Ink, fontSize = 24.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(4.dp))
        Text(ui.customerName ?: "Customer", color = Primary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        ui.scannedTagUid?.let {
            Spacer(Modifier.height(2.dp))
            Text("Tag UID $it", color = Mute, fontSize = 12.sp)
        }

        Spacer(Modifier.height(22.dp))

        // Itemized list of what was added.
        Column(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(PaperSurf).padding(16.dp),
        ) {
            Text(if (ui.chargedCents > 0) "Added to open ticket" else "Paid for",
                color = Ink3, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            ui.cart.forEach { line -> ParkLineRow(line, currency) }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFE2E8F0)))
            Spacer(Modifier.height(10.dp))
            if (ui.coinsApplied > 0) {
                Row(modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                    Text("${ui.coinsApplied} coins", color = Mute, fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f))
                    Text("−${ui.coinsValueCents.formatMoneyWithCode(currency)}",
                        color = Primary, fontWeight = FontWeight.Bold)
                }
            }
            Row(modifier = Modifier.fillMaxWidth()) {
                Text("Charged", color = Mute, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Text(ui.chargedCents.formatMoneyWithCode(currency), color = Ink, fontWeight = FontWeight.Bold)
            }
            ui.pointsAfter?.let {
                Spacer(Modifier.height(6.dp))
                Text("$it coins left", color = Mute, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }

        Spacer(Modifier.height(14.dp))

        // Resulting open ticket (or remaining credit if the tag covered it).
        Box(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(if (owing) Color(0xFFFEE2E2) else PrimaryWash).padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (owing) "Open ticket now" else "Balance now",
                    color = if (owing) Bad else Ink, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                Text((if (owing) -ui.newBalanceCents else ui.newBalanceCents).formatMoneyWithCode(currency),
                    color = if (owing) Bad else Primary, fontWeight = FontWeight.Black, fontSize = 20.sp)
            }
        }

        Spacer(Modifier.height(28.dp))
        Box(
            modifier = Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(14.dp))
                .background(Ink).clickable(onClick = onDone),
            contentAlignment = Alignment.Center,
        ) {
            Text("Done", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }
}

@Composable
private fun ParkLineRow(line: CartLine, currency: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${line.qty}×", color = Mute, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.width(32.dp))
        Text(line.name, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text(line.lineTotalCents.formatMoneyWithCode(currency), color = Ink,
            fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}
