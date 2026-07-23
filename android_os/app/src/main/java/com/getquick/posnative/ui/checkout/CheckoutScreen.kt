package com.getquick.posnative.ui.checkout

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Contactless
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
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
import com.getquick.posnative.ui.theme.Warn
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
import com.getquick.posnative.util.formatMoney
import com.getquick.posnative.util.formatMoneyWithCode

@Composable
fun CheckoutScreen(
    onCancel: () -> Unit,
    onCompleted: () -> Unit,
    onEnroll: (String) -> Unit = {},
    enrolledTagUid: String? = null,
    onEnrolledHandled: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val vm: CheckoutVm = viewModel(factory = CheckoutVm.Factory(ctx, ctx.sl))
    val ui by vm.ui.collectAsStateWithLifecycle()
    val currency by ctx.sl.session.currencyFlow.collectAsState(initial = "USD")
    // Charging a tag is a live server call — block it (and show why) while the backend is unreachable.
    val offline by ctx.sl.syncManager.offline.collectAsStateWithLifecycle()

    // The enroll screen just bound a profile to this tag — pull the fresh copy so the block clears.
    LaunchedEffect(enrolledTagUid) {
        enrolledTagUid?.let { vm.reload(it); onEnrolledHandled() }
    }

    if (ui.completed) {
        ReceiptScreen(
            totalCents = ui.totalCents,
            method = ui.method,
            changeCents = if (ui.method == PayMethod.CASH) ui.changeCents else 0,
            tagBalanceAfterCents = ui.tagBalanceAfterCents,
            coinsApplied = ui.coinsApplied,
            coinsValueCents = ui.coinsValueCents,
            coinsLeft = ui.tagPointsAfter,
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
                .padding(horizontal = 12.dp, vertical = 8.dp),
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
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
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
                        ui.totalCents.formatMoneyWithCode(currency),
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
                }
            }

            // Itemized cart — flows within the scrollable body.
            if (ui.cart.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                ) {
                    ui.cart.forEach { line ->
                        CartLineRow(line = line, currency = currency)
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            // Tap (RFID/NFC) is the only payment method. A tag with no customer profile can't be
            // charged — show the "Not Assigned" prompt (register / enroll) in place of the balance.
            if (ui.needsAssignment) {
                NotAssignedPrompt(
                    onAssign = { vm.openCustomerPicker() },
                    onEnroll = { ui.scannedTagUid?.let(onEnroll) },
                    onRescan = vm::clearTag,
                )
            } else {
                TapPanel(
                    scannedTagUid = ui.scannedTagUid,
                    balanceCents = ui.tagBalanceCents,
                    looking = ui.lookingBalance,
                    sufficient = !ui.willRunTab,
                    dueCents = ui.remainderCents,
                    currency = currency,
                    customerName = ui.customerName,
                    onScanned = vm::onTagScanned,
                    onRescan = vm::clearTag,
                )
                // Coins are a live call, so they follow the same offline block as the charge itself.
                if (ui.coinsOffered) {
                    Spacer(Modifier.height(10.dp))
                    CoinsPanel(ui = ui, vm = vm, currency = currency,
                        enabled = !ui.processing && !offline)
                }
            }

            // The scanned tag is over the outstanding cap — charging AND parking are blocked until
            // settled below it, unless the coins clear the whole sale and leave the balance alone.
            if (ui.overCap) {
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (ui.overCapBlocks) Color(0xFFFEE2E2) else Color(0xFFFEF3C7))
                        .padding(12.dp),
                ) {
                    Text(
                        "⚠ Over the ${ui.tabLimitCents.formatMoneyWithCode(currency)} open-ticket cap — owes ${ui.tagOutstandingCents.formatMoneyWithCode(currency)}. " +
                            if (ui.overCapBlocks) "Settle below the cap to continue."
                            else "The coins cover this sale, so it can still go through.",
                        color = if (ui.overCapBlocks) Bad else Warn,
                        fontWeight = FontWeight.Bold, fontSize = 13.sp,
                    )
                }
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

            Spacer(Modifier.height(16.dp))
        }

        // Pinned pay action — always visible below the scrollable body. Coins (if any) come off
        // first, then the tag is debited for what's left, opening/extending the customer's open
        // ticket if the tag is short (the tap panel above shows "opens a ticket → owes $X").
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            val canComplete = !ui.processing && ui.rfidReady && !ui.overCapBlocks && !ui.needsAssignment && !offline
            if (offline) {
                Text(
                    "Offline — reconnect to charge this tag or pay with coins.",
                    color = Warn, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                )
            }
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
                        ui.processing          -> "Processing…"
                        ui.coinsApplied <= 0   -> "Charge Tag · ${ui.totalCents.formatMoneyWithCode(currency)}"
                        ui.remainderCents == 0 -> "Pay with ${ui.coinsApplied} coins"
                        else                   -> "Pay ${ui.coinsApplied} coins + ${ui.remainderCents.formatMoneyWithCode(currency)}"
                    },
                    color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                )
            }
        }
    }

    if (ui.showCustomerPicker) CustomerPickerDialog(ui, vm, offline)
}

/** Prompt shown on checkout when a tapped tag has no customer profile behind it. */
@Composable
private fun NotAssignedPrompt(
    onAssign: () -> Unit,
    onEnroll: () -> Unit,
    onRescan: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PrimaryWash)
            .padding(16.dp),
    ) {
        Text("Not Assigned", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(
            "This tag isn't linked to a customer. Register it to an existing customer, " +
                "or enroll a new profile.",
            color = Ink3, fontSize = 13.sp,
        )
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = onAssign,
            modifier = Modifier.fillMaxWidth().height(46.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Primary),
        ) {
            Text("Assign to Customer", fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(8.dp))
        Box(
            modifier = Modifier.fillMaxWidth().height(46.dp)
                .clip(RoundedCornerShape(12.dp))
                .border(1.5.dp, Primary, RoundedCornerShape(12.dp))
                .clickable(onClick = onEnroll),
            contentAlignment = Alignment.Center,
        ) {
            Text("Enroll customer", color = Primary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier.fillMaxWidth().height(40.dp).clickable(onClick = onRescan),
            contentAlignment = Alignment.Center,
        ) {
            Text("Tap a different tag", color = Mute, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * Coin tender for the tapped tag. With splitting off it is all-or-nothing: one action when the
 * customer's coins cover the whole sale, and a plain note when they don't (the money path is left
 * exactly as it was). With splitting on, staff choose how many coins to put in — capped at what
 * the sale needs and what the customer holds — and the panel shows the resulting split.
 */
@Composable
private fun CoinsPanel(ui: CheckoutUi, vm: CheckoutVm, currency: String, enabled: Boolean) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PrimaryWash)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Pay with coins", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f))
            Text("${ui.tagPointsBalance} coins", color = Mute, fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(4.dp))
        Text("This sale takes ${ui.coinsForFullSale} coins.", color = Ink3, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))

        if (!ui.coinsPartialEnabled) {
            if (!ui.coinsCoverSale) {
                Text(
                    "Not enough coins for the whole sale — charge the tag as usual.",
                    color = Ink3, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                )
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
                // Whole coins only, and setCoins clamps to what the sale can take, so a fat-fingered
                // count snaps back to the most this customer could put in rather than being declined.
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
            Text("Up to ${ui.maxCoins} coins on this sale.", color = Mute, fontSize = 12.sp)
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
            if (ui.coinsApplied > 0) {
                Spacer(Modifier.height(14.dp))
                SplitRow("${ui.coinsApplied} coins",
                    "−${ui.coinsValueCents.formatMoneyWithCode(currency)}", Primary)
                Spacer(Modifier.height(6.dp))
                SplitRow("Money still due",
                    ui.remainderCents.formatMoneyWithCode(currency), Ink)
            }
        }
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
private fun CustomerPickerDialog(ui: CheckoutUi, vm: CheckoutVm, offline: Boolean) {
    AlertDialog(
        onDismissRequest = { vm.closeCustomerPicker() },
        title = { Text("Assign to Customer", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                OutlinedTextField(
                    value = ui.customerQuery, onValueChange = vm::setCustomerQuery,
                    modifier = Modifier.fillMaxWidth(), singleLine = true,
                    placeholder = { Text("Search name or phone", color = Mute2) },
                    shape = RoundedCornerShape(12.dp),
                )
                if (offline) {
                    Spacer(Modifier.height(10.dp))
                    Text("Offline — reconnect to assign a customer.",
                        color = Warn, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
                Spacer(Modifier.height(10.dp))
                when {
                    ui.loadingCustomers -> Text("Loading…", color = Mute, fontSize = 13.sp)
                    ui.customerResults.isEmpty() -> Text("No customers found.", color = Mute, fontSize = 13.sp)
                    else -> LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(ui.customerResults) { c ->
                            val disabled = c.has_tag
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = !disabled && !ui.processing && !offline) { vm.assignCustomer(c.id) }
                                    .padding(horizontal = 8.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(c.name, color = if (disabled) Mute2 else Ink,
                                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                    if (!c.phone.isNullOrBlank()) {
                                        Text(c.phone, color = Mute, fontSize = 12.sp)
                                    }
                                }
                                if (disabled) Text("has tag", color = Mute2, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = { vm.closeCustomerPicker() }) { Text("Cancel") } },
    )
}

@Composable
private fun CartLineRow(line: CartLine, currency: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(line.name, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(
                "${line.qty} × ${line.unitPriceCents.formatMoney()}",
                color = Ink3, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            )
        }
        Spacer(Modifier.width(12.dp))
        Text(
            line.lineTotalCents.formatMoneyWithCode(currency),
            color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun TapPanel(
    scannedTagUid: String?,
    balanceCents: Int?,
    looking: Boolean,
    sufficient: Boolean,
    dueCents: Int,          // what the tag still has to cover — the total, less any coins applied
    currency: String,
    customerName: String?,
    onScanned: (String) -> Unit,
    onRescan: () -> Unit,
) {
    val ctx = LocalContext.current
    val state = nfcState(ctx)

    // Arm the reader only while this panel is shown and no tag is captured yet.
    NfcReaderEffect(active = state == NfcState.READY && scannedTagUid == null, onTag = onScanned)

    val loaded = scannedTagUid != null && !looking && balanceCents != null
    // Nothing left for the tag to cover reads as covered, however little is on it.
    val covered = sufficient || dueCents == 0
    val bg = when {
        loaded && covered  -> Color(0xFFD1FAE5)   // green
        loaded && !covered -> Color(0xFFFEE2E2)   // red
        else               -> PrimaryWash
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
                loaded && covered  -> Good
                loaded && !covered -> Bad
                else               -> Primary
            },
            modifier = Modifier.size(32.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            when {
                scannedTagUid != null && looking -> {
                    Text("Tag $scannedTagUid", color = Ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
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
                    // Who tapped — customer name + the tag's UID, so staff can confirm at a glance.
                    if (!customerName.isNullOrBlank()) {
                        Text(customerName, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("Tag UID $scannedTagUid", color = Ink3, fontSize = 11.sp,
                        fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (owing) "Open ticket ${(-balanceCents).formatMoneyWithCode(currency)}"
                        else "Balance ${balanceCents.formatMoneyWithCode(currency)}",
                        color = if (owing) Bad else Ink, fontSize = 16.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(2.dp))
                    // A short balance is no longer a decline — it opens/extends the open ticket (capped).
                    val newOutstanding = dueCents - balanceCents
                    Text(
                        when {
                            dueCents == 0 -> "the coins cover this sale"
                            sufficient    -> "covers ${dueCents.formatMoney()}"
                            else          -> "opens a ticket → owes ${newOutstanding.formatMoney()}"
                        },
                        color = if (covered) Good else Warn, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                    )
                }
                state == NfcState.READY -> {
                    Text("Tap RFID tag", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    Text("Hold the tag to the back of the device…", color = Ink3, fontSize = 12.sp)
                }
                state == NfcState.DISABLED -> {
                    Text("NFC is off", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    Text("Enable NFC in system settings to tap tags.", color = Ink3, fontSize = 12.sp)
                }
                else -> {
                    Text("No NFC on this device", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(2.dp))
                    Text("This device can't read RFID tags.", color = Ink3, fontSize = 12.sp)
                }
            }
        }
        if (scannedTagUid != null) {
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
    tagBalanceAfterCents: Int?,
    coinsApplied: Int,
    coinsValueCents: Int,
    coinsLeft: Int?,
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
                // Coins that covered the whole sale never touched the money balance, so quoting one
                // here would read as a charge that never happened.
                PayMethod.TAP_TO_PAY -> when {
                    coinsValueCents >= totalCents && coinsApplied > 0 -> "Coins"
                    tagBalanceAfterCents == null -> "RFID Tag"
                    tagBalanceAfterCents < 0     -> "RFID Tag · Open ticket ${(-tagBalanceAfterCents).formatMoneyWithCode(currency)}"
                    else                          -> "RFID Tag · Balance ${tagBalanceAfterCents.formatMoneyWithCode(currency)}"
                }
            },
            color = Mute,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        if (coinsApplied > 0) {
            Spacer(Modifier.height(4.dp))
            Text(
                "$coinsApplied coins · ${coinsValueCents.formatMoneyWithCode(currency)}" +
                    (coinsLeft?.let { " · $it left" } ?: ""),
                color = Primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            if (didSync) "✓ Sent"
            else "⏳ Saved on this device · will send when you're back online",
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
