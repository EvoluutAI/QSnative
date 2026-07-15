package com.getquick.posnative.ui.topup

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.getquick.posnative.api.LedgerEntryDto
import com.getquick.posnative.nfc.NfcReaderEffect
import com.getquick.posnative.nfc.NfcState
import com.getquick.posnative.nfc.nfcState
import com.getquick.posnative.sl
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
fun TopUpScreen(
    onBack: () -> Unit,
    onEnroll: (String) -> Unit = {},
    enrolledKeyfob: String? = null,
    onEnrolledHandled: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val vm: TopUpVm = viewModel(factory = TopUpVm.Factory(ctx, ctx.sl))
    val ui by vm.ui.collectAsStateWithLifecycle()
    val currency by ctx.sl.session.currencyFlow.collectAsState(initial = "USD")
    val role by ctx.sl.session.userRoleFlow.collectAsState(initial = null)
    val canVoid = role == "manager" || role == "admin"
    var voidTarget by remember { mutableStateOf<LedgerEntryDto?>(null) }
    val denominations by ctx.sl.session.denominationsFlow
        .collectAsState(initial = com.getquick.posnative.data.SessionStore.DEFAULT_DENOMS)

    // The enroll screen just bound a profile to this wristband — pull the fresh copy.
    LaunchedEffect(enrolledKeyfob) {
        enrolledKeyfob?.let { vm.reload(it); onEnrolledHandled() }
    }

    // photo_url is stored relative to admin/; resolve it against the *runtime* server URL.
    val photoUrl by produceState<String?>(null, ui.customer?.photo_url) {
        value = ctx.sl.accountRepo.imageUrl(ui.customer?.photo_url)
    }

    // Arm the reader whenever no wristband is loaded (initial state, or after "top up another").
    val nfc = nfcState(ctx)
    NfcReaderEffect(active = nfc == NfcState.READY && ui.keyfob == null, onTag = vm::onKeyfobScanned)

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
                onClick = onBack,
                modifier = Modifier.clip(CircleShape).background(Color(0xFFD5DEE8)),
            ) {
                Icon(Icons.Outlined.ArrowBack, contentDescription = "Back", tint = Ink)
            }
            Spacer(Modifier.weight(1f))
            Text("Top Up Wristband", color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                modifier = Modifier.padding(end = 12.dp))
        }

        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp)) {

            when {
                // ---- Success ----
                ui.actionDone -> SuccessPanel(
                    isPoints = ui.newPointsBalance != null,
                    amountCents = ui.lastAddedCents,
                    newBalanceCents = ui.newBalanceCents ?: 0,
                    isCharge = ui.lastActionCharge,
                    pointsDelta = ui.lastPointsDelta,
                    newPointsBalance = ui.newPointsBalance ?: 0,
                    pointsLabel = ui.lastPointsLabel,
                    keyfob = ui.keyfob ?: "",
                    currency = currency,
                    onProfile = vm::continueOnProfile,
                    onAnother = vm::reset,
                    onDone = onBack,
                )

                // ---- No wristband tapped yet ----
                ui.keyfob == null -> TapPrompt(nfc)

                // ---- Wristband loaded: balance, top-up, and spend statement ----
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
                ) {
                    item {
                        WristbandHeader(
                            keyfob = ui.keyfob!!,
                            holder = ui.holderInput,
                            found = ui.found,
                            looking = ui.looking,
                            balanceCents = ui.currentBalanceCents,
                            pointsBalance = ui.pointsBalance,
                            currency = currency,
                            photoUrl = photoUrl,
                        )
                    }
                    if (ui.needsEnrollment) {
                        item { EnrollPrompt(isNewWristband = !ui.found,
                            onAssign = { vm.openCustomerPicker() },
                            onEnroll = { onEnroll(ui.keyfob!!) }) }
                    }
                    item { TopUpControls(ui, vm, currency, denominations) }

                    // ---- Spend / activity statement ----
                    item {
                        Spacer(Modifier.height(26.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Activity", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f))
                            if (ui.totalEntries > 0) {
                                Text("${ui.totalEntries} entr${if (ui.totalEntries == 1) "y" else "ies"}",
                                    color = Mute, fontSize = 12.sp)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                    when {
                        ui.looking -> item {
                            Text("Loading…", color = Mute, fontSize = 13.sp,
                                modifier = Modifier.padding(vertical = 12.dp))
                        }
                        ui.entries.isEmpty() -> item {
                            Text("No activity on this wristband yet.", color = Mute, fontSize = 13.sp,
                                modifier = Modifier.padding(vertical = 12.dp))
                        }
                        else -> items(ui.entries) { e ->
                            LedgerRow(e, currency, canVoid = canVoid, onVoid = { voidTarget = e })
                        }
                    }
                    // "See more" — reveal the full history beyond the last 10.
                    if (ui.hasMoreActivity || ui.loadingMore) {
                        item {
                            Box(
                                Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp)
                                    .clip(RoundedCornerShape(12.dp)).background(PrimaryWash)
                                    .clickable(enabled = !ui.loadingMore, onClick = vm::seeMoreActivity)
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (ui.loadingMore) "Loading…"
                                    else "See all ${ui.totalEntries} transactions",
                                    color = Primary, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    voidTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { voidTarget = null },
            title = { Text("Void this purchase?") },
            text = {
                Text("${kotlin.math.abs(target.amount_cents).formatMoneyWithCode(currency)} will be " +
                    "credited back to the customer's band.")
            },
            confirmButton = {
                TextButton(onClick = { vm.voidEntry(target.id); voidTarget = null }) {
                    Text("Void & refund", color = Bad, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { voidTarget = null }) { Text("Cancel") } },
        )
    }

    if (ui.pickerOpen) CustomerPickerDialog(ui, vm)
}

@Composable
private fun TapPrompt(nfc: NfcState) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier.size(110.dp).clip(CircleShape).background(PrimaryWash),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.Contactless, contentDescription = null, tint = Primary,
                modifier = Modifier.size(56.dp))
        }
        Spacer(Modifier.height(24.dp))
        when (nfc) {
            NfcState.READY -> {
                Text("Tap a wristband to top up", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("Hold the RFID wristband to the back of the device.",
                    color = Mute, fontSize = 13.sp)
            }
            NfcState.DISABLED -> {
                Text("NFC is off", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("Turn on NFC in system settings, then reopen this screen.",
                    color = Mute, fontSize = 13.sp)
            }
            NfcState.UNSUPPORTED -> {
                Text("No NFC on this device", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("This device can't read RFID wristbands.", color = Mute, fontSize = 13.sp)
            }
        }
    }
}

/** Prompt shown when a tapped wristband has no customer profile behind it. */
@Composable
private fun EnrollPrompt(isNewWristband: Boolean, onAssign: () -> Unit, onEnroll: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(PrimaryWash)
            .padding(16.dp),
    ) {
        Text(
            if (isNewWristband) "Unregistered band" else "This wristband has no profile",
            color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Assign it to an existing customer, or enroll a new one with a photo.",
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
            Text(if (isNewWristband) "Enroll customer" else "Add profile",
                color = Primary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CustomerPickerDialog(ui: TopUpUi, vm: TopUpVm) {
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
                Spacer(Modifier.height(10.dp))
                when {
                    ui.loadingCustomers -> Text("Loading…", color = Mute, fontSize = 13.sp)
                    ui.customers.isEmpty() -> Text("No customers found.", color = Mute, fontSize = 13.sp)
                    else -> LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(ui.customers) { c ->
                            val disabled = c.has_band
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                    .clickable(enabled = !disabled && !ui.processing) { vm.assignCustomer(c.id) }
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
                                if (disabled) Text("has band", color = Mute2, fontSize = 12.sp)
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
private fun WristbandHeader(
    keyfob: String,
    holder: String,
    found: Boolean,
    looking: Boolean,
    balanceCents: Int,
    pointsBalance: Int,
    currency: String,
    photoUrl: String? = null,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Ink)
            .padding(20.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (photoUrl != null) {
                    AsyncImage(
                        model = photoUrl,
                        contentDescription = "Customer photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(36.dp).clip(CircleShape).background(Ink2),
                    )
                } else {
                    Icon(Icons.Outlined.Contactless, contentDescription = null, tint = Color(0xFF94A3B8),
                        modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    if (holder.isNotBlank()) holder else if (found) "Wristband $keyfob" else "New wristband",
                    color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                if (!found && !looking) {
                    Box(
                        modifier = Modifier.clip(RoundedCornerShape(999.dp))
                            .background(Color(0x33FFFFFF)).padding(horizontal = 8.dp, vertical = 3.dp),
                    ) { Text("NEW", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black) }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text("Keyfob $keyfob", color = Color(0xFF94A3B8), fontSize = 11.sp)
            Spacer(Modifier.height(14.dp))
            val owing = balanceCents < 0
            Text(
                if (owing) "Outstanding balance" else "Current balance",
                color = if (owing) Color(0xFFFCA5A5) else Color(0xFFCBD5E1),
                fontSize = 11.sp, fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(2.dp))
            if (looking) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp,
                    modifier = Modifier.size(22.dp))
            } else if (owing) {
                Text((-balanceCents).formatMoneyWithCode(currency), color = Color(0xFFFCA5A5),
                    fontSize = 30.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(2.dp))
                Text("owed — add credit to settle", color = Color(0xFFFCA5A5), fontSize = 11.sp)
            } else {
                Text(balanceCents.formatMoneyWithCode(currency), color = Color.White,
                    fontSize = 30.sp, fontWeight = FontWeight.Black)
            }
            // Loyalty points, sharing the same wristband as the money.
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x22FFFFFF)))
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$pointsBalance", color = Color(0xFFFCD34D), fontSize = 22.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.width(6.dp))
                Text("loyalty points", color = Color(0xFFCBD5E1), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun SuccessPanel(
    isPoints: Boolean,
    amountCents: Int,
    newBalanceCents: Int,
    isCharge: Boolean,
    pointsDelta: Int,
    newPointsBalance: Int,
    pointsLabel: String,
    keyfob: String,
    currency: String,
    onProfile: () -> Unit,
    onAnother: () -> Unit,
    onDone: () -> Unit,
) {
    val owing = newBalanceCents < 0
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(40.dp))
        Box(
            modifier = Modifier.size(96.dp).clip(CircleShape).background(Color(0xFFD1FAE5)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Good,
                modifier = Modifier.size(56.dp))
        }
        Spacer(Modifier.height(20.dp))
        if (isPoints) {
            val earned = pointsDelta >= 0
            Text("${if (earned) "+" else "−"}${kotlin.math.abs(pointsDelta)} pts · $pointsLabel",
                color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(6.dp))
            Text("New points balance", color = Mute, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text("$newPointsBalance", color = Primary, fontSize = 42.sp, fontWeight = FontWeight.Black)
        } else {
            Text("${amountCents.formatMoney()} ${if (isCharge) "charged" else "added"}",
                color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(6.dp))
            Text(if (owing) "Outstanding balance" else "New balance",
                color = Mute, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text((if (owing) -newBalanceCents else newBalanceCents).formatMoneyWithCode(currency),
                color = if (owing) Bad else Primary, fontSize = 42.sp, fontWeight = FontWeight.Black)
        }
        Spacer(Modifier.height(4.dp))
        Text("Keyfob $keyfob", color = Mute, fontSize = 12.sp)

        Spacer(Modifier.weight(1f))
        Box(
            modifier = Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(14.dp))
                .background(Primary).clickable(onClick = onProfile),
            contentAlignment = Alignment.Center,
        ) { Text("Continue to profile", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp))
                .background(PrimaryWash).clickable(onClick = onAnother),
            contentAlignment = Alignment.Center,
        ) { Text("Another wristband", color = Primary, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp).height(52.dp)
                .clip(RoundedCornerShape(14.dp)).background(Ink).clickable(onClick = onDone),
            contentAlignment = Alignment.Center,
        ) { Text("Done", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
    }
}

@Composable
private fun TopUpControls(ui: TopUpUi, vm: TopUpVm, currency: String, denominations: List<Int>) {
    val mode = ui.mode
    val charging = mode == BandMode.CHARGE
    val isMoney = mode == BandMode.ADD_CREDIT || mode == BandMode.CHARGE
    val accent = when (mode) {
        BandMode.CHARGE -> Bad
        BandMode.EARN   -> Good
        else            -> Primary
    }

    Spacer(Modifier.height(18.dp))
    // Mode toggle — money (add / charge) on top, points (add / redeem) below.
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFFE7EDF3)).padding(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ModeTab("Add Credit", selected = mode == BandMode.ADD_CREDIT, accent = Primary, modifier = Modifier.weight(1f)) {
                vm.setMode(BandMode.ADD_CREDIT)
            }
            ModeTab("Charge", selected = mode == BandMode.CHARGE, accent = Bad, modifier = Modifier.weight(1f)) {
                vm.setMode(BandMode.CHARGE)
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ModeTab("Add Points", selected = mode == BandMode.EARN, accent = Good, modifier = Modifier.weight(1f)) {
                vm.setMode(BandMode.EARN)
            }
            ModeTab("Redeem Points", selected = mode == BandMode.REDEEM, accent = Primary, modifier = Modifier.weight(1f)) {
                vm.setMode(BandMode.REDEEM)
            }
        }
    }

    Spacer(Modifier.height(16.dp))

    when {
        isMoney -> {
            Text(if (charging) "Amount to Charge ($currency)" else "Amount to Add ($currency)",
                color = Ink3, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            // Quick-tap presets.
            denominations.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { c ->
                        DenomButton(
                            label = c.formatMoney(),
                            selected = ui.amountCents == c,
                            accent = accent,
                            modifier = Modifier.weight(1f),
                            onClick = { vm.applyQuick(c) },
                        )
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            // Custom-amount bar — any amount staff type.
            OutlinedTextField(
                value = ui.amount, onValueChange = vm::setAmount, modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Custom amount", color = Mute2) },
                leadingIcon = { Text("$", color = Mute, fontWeight = FontWeight.Bold) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                shape = RoundedCornerShape(12.dp), singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = PaperSurf, focusedContainerColor = PaperSurf),
            )
            if (!charging) {
                Spacer(Modifier.height(12.dp))
                Text("Holder (optional)", color = Ink3, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = ui.holderInput, onValueChange = vm::setHolder, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Name on wristband", color = Mute2) },
                    shape = RoundedCornerShape(12.dp), singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = PaperSurf, focusedContainerColor = PaperSurf),
                )
            }
        }
        mode == BandMode.EARN -> {
            Text("Award points for an activity", color = Ink3, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            if (ui.activities.isEmpty()) {
                Text("No activities configured yet. Add them in the admin panel.",
                    color = Mute, fontSize = 13.sp)
            } else {
                ui.activities.forEach { a ->
                    PickRow(
                        title = a.name,
                        trailing = "+${a.pointsValue} pts",
                        selected = ui.selectedActivityId == a.id,
                        accent = Good,
                        enabled = true,
                        onClick = { vm.selectActivity(a.id) },
                    )
                }
            }
        }
        else -> { // REDEEM
            Text("Redeem points for a reward", color = Ink3, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text("${ui.pointsBalance} pts available", color = Mute, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            if (ui.rewards.isEmpty()) {
                Text("No rewards configured yet. Add them in the admin panel.",
                    color = Mute, fontSize = 13.sp)
            } else {
                ui.rewards.forEach { r ->
                    val affordable = ui.canAfford(r.pointsCost)
                    PickRow(
                        title = r.name,
                        trailing = "−${r.pointsCost} pts",
                        selected = ui.selectedRewardId == r.id,
                        accent = Primary,
                        enabled = affordable,
                        onClick = { vm.selectReward(r.id) },
                    )
                }
            }
        }
    }

    ui.error?.let {
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0xFFFEE2E2)).padding(12.dp)) {
            Text(it, color = Bad, fontWeight = FontWeight.Medium, fontSize = 13.sp)
        }
    }
    if (isMoney && ui.amountCents > 0) {
        Spacer(Modifier.height(16.dp))
        // Charge subtracts; top-up adds. A resulting negative shows as outstanding.
        val newBal = if (charging) ui.currentBalanceCents - ui.amountCents
                     else ui.currentBalanceCents + ui.amountCents
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                .background(if (charging) Color(0xFFFDECEC) else PrimaryWash).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (newBal < 0) "New outstanding" else "New balance",
                color = Ink2, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text((if (newBal < 0) -newBal else newBal).formatMoneyWithCode(currency),
                color = if (newBal < 0) Bad else accent, fontWeight = FontWeight.Black, fontSize = 20.sp)
        }
    }
    Spacer(Modifier.height(14.dp))
    val label = when (mode) {
        BandMode.ADD_CREDIT -> if (ui.processing) "Adding…"
            else "Add Credit" + if (ui.amountCents > 0) " · ${ui.amountCents.formatMoney()}" else ""
        BandMode.CHARGE -> if (ui.processing) "Charging…"
            else "Charge" + if (ui.amountCents > 0) " · ${ui.amountCents.formatMoney()}" else ""
        BandMode.EARN -> {
            val pts = ui.activities.firstOrNull { it.id == ui.selectedActivityId }?.pointsValue
            if (ui.processing) "Awarding…" else if (pts != null) "Award $pts pts" else "Award points"
        }
        BandMode.REDEEM -> {
            val rw = ui.rewards.firstOrNull { it.id == ui.selectedRewardId }
            if (ui.processing) "Redeeming…" else if (rw != null) "Redeem · ${rw.name}" else "Redeem"
        }
    }
    Box(
        Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(14.dp))
            .background(if (ui.canAct) accent else Mute2)
            .clickable(enabled = ui.canAct, onClick = vm::submit),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
}

@Composable
private fun PickRow(
    title: String,
    trailing: String,
    selected: Boolean,
    accent: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) accent.copy(alpha = 0.12f) else PaperSurf)
            .then(if (selected) Modifier.border(1.5.dp, accent, RoundedCornerShape(12.dp)) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = if (enabled) Ink else Mute2, fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold, modifier = Modifier.weight(1f))
        Text(trailing, color = if (enabled) accent else Mute2, fontSize = 14.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun ModeTab(label: String, selected: Boolean, accent: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier.height(40.dp).clip(RoundedCornerShape(9.dp))
            .background(if (selected) accent else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (selected) Color.White else Ink2,
            fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun LedgerRow(
    e: LedgerEntryDto,
    currency: String,
    canVoid: Boolean = false,
    onVoid: () -> Unit = {},
) {
    val credit = e.amount_cents >= 0
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(entryTitle(e), color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(2.dp))
            Text(entrySubtitle(e), color = Mute, fontSize = 12.sp)
        }
        // Managers/admins can reverse a purchase, crediting the band back.
        if (canVoid && e.type == "charge") {
            Text("Void", color = Bad, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onVoid)
                    .padding(horizontal = 10.dp, vertical = 6.dp))
        }
        Spacer(Modifier.width(6.dp))
        Text(
            (if (credit) "+" else "−") + kotlin.math.abs(e.amount_cents).formatMoney(),
            color = if (credit) Good else Ink,
            fontSize = 15.sp, fontWeight = FontWeight.Black,
        )
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0xFFEFF2F6)))
}

private fun entryTitle(e: LedgerEntryDto): String = when {
    e.items.isNotEmpty() -> e.items.joinToString(", ") { if (it.qty > 1) "${it.name} ×${it.qty}" else it.name }
    e.type == "topup"      -> "Top-up"
    e.type == "charge"     -> "Purchase"
    e.type == "adjustment" -> "Adjustment"
    e.type == "refund"     -> "Refund"
    else -> e.type.replaceFirstChar { it.uppercase() }
}

private fun entrySubtitle(e: LedgerEntryDto): String {
    val date = formatEntryTime(e.created_at)
    val note = e.note?.removePrefix("admin: ")?.takeIf { it.isNotBlank() && e.type == "adjustment" }
    return listOfNotNull(date.takeIf { it.isNotBlank() }, note).joinToString(" · ")
}

private fun formatEntryTime(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    return runCatching {
        java.time.OffsetDateTime.parse(iso)
            .atZoneSameInstant(java.time.ZoneId.systemDefault())
            .format(java.time.format.DateTimeFormatter.ofPattern("MMM d, HH:mm"))
    }.getOrDefault("")
}

@Composable
private fun DenomButton(
    label: String,
    selected: Boolean,
    accent: Color = Primary,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(52.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) accent else PaperSurf)
            .border(1.5.dp, if (selected) accent else Color(0xFFD9E1EC), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (selected) Color.White else Ink,
            fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}
