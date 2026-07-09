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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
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
import com.getquick.posnative.util.formatMoney
import com.getquick.posnative.util.formatMoneyWithCode

@Composable
fun TopUpScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val vm: TopUpVm = viewModel(factory = TopUpVm.Factory(ctx, ctx.sl))
    val ui by vm.ui.collectAsStateWithLifecycle()
    val currency by ctx.sl.session.currencyFlow.collectAsState(initial = "USD")

    // Arm the reader whenever no card is loaded (initial state, or after "top up another").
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
            Text("Top Up Card", color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                modifier = Modifier.padding(end = 12.dp))
        }

        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp)) {

            when {
                // ---- Success ----
                ui.newBalanceCents != null -> SuccessPanel(
                    addedCents = ui.lastAddedCents,
                    newBalanceCents = ui.newBalanceCents!!,
                    keyfob = ui.keyfob ?: "",
                    currency = currency,
                    onAnother = vm::reset,
                    onDone = onBack,
                )

                // ---- No card tapped yet ----
                ui.keyfob == null -> TapPrompt(nfc)

                // ---- Card loaded: balance, top-up, and spend statement ----
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
                ) {
                    item {
                        CardHeader(
                            keyfob = ui.keyfob!!,
                            holder = ui.holderInput,
                            found = ui.found,
                            looking = ui.looking,
                            balanceCents = ui.currentBalanceCents,
                            currency = currency,
                        )
                    }
                    item { TopUpControls(ui, vm, currency) }

                    // ---- Spend / activity statement ----
                    item {
                        Spacer(Modifier.height(26.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Activity", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f))
                            if (ui.entries.isNotEmpty()) {
                                Text("${ui.entries.size} entr${if (ui.entries.size == 1) "y" else "ies"}",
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
                            Text("No activity on this card yet.", color = Mute, fontSize = 13.sp,
                                modifier = Modifier.padding(vertical = 12.dp))
                        }
                        else -> items(ui.entries) { e -> LedgerRow(e, currency) }
                    }
                }
            }
        }
    }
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
                Text("Tap a card to top up", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text("Hold the RFID card to the back of the device.",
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
                Text("This device can't read RFID cards.", color = Mute, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun CardHeader(
    keyfob: String,
    holder: String,
    found: Boolean,
    looking: Boolean,
    balanceCents: Int,
    currency: String,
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
                Icon(Icons.Outlined.Contactless, contentDescription = null, tint = Color(0xFF94A3B8),
                    modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (holder.isNotBlank()) holder else if (found) "Card $keyfob" else "New card",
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
            Text("Current balance", color = Color(0xFFCBD5E1), fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            if (looking) {
                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp,
                    modifier = Modifier.size(22.dp))
            } else {
                Text(balanceCents.formatMoneyWithCode(currency), color = Color.White,
                    fontSize = 30.sp, fontWeight = FontWeight.Black)
            }
        }
    }
}

@Composable
private fun SuccessPanel(
    addedCents: Int,
    newBalanceCents: Int,
    keyfob: String,
    currency: String,
    onAnother: () -> Unit,
    onDone: () -> Unit,
) {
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
        Text("${addedCents.formatMoney()} added", color = Ink, fontSize = 22.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(6.dp))
        Text("New balance", color = Mute, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        Text(newBalanceCents.formatMoneyWithCode(currency), color = Primary, fontSize = 42.sp,
            fontWeight = FontWeight.Black)
        Spacer(Modifier.height(4.dp))
        Text("Keyfob $keyfob", color = Mute, fontSize = 12.sp)

        Spacer(Modifier.weight(1f))
        Box(
            modifier = Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp))
                .background(PrimaryWash).clickable(onClick = onAnother),
            contentAlignment = Alignment.Center,
        ) { Text("Top up another card", color = Primary, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp).height(56.dp)
                .clip(RoundedCornerShape(14.dp)).background(Ink).clickable(onClick = onDone),
            contentAlignment = Alignment.Center,
        ) { Text("Done", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
    }
}

@Composable
private fun TopUpControls(ui: TopUpUi, vm: TopUpVm, currency: String) {
    Spacer(Modifier.height(20.dp))
    Text("Amount to Add ($currency)", color = Ink3, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = ui.amount, onValueChange = vm::setAmount, modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("0.00", color = Mute2) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        shape = RoundedCornerShape(12.dp), singleLine = true,
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = PaperSurf, focusedContainerColor = PaperSurf),
    )
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(500, 1000, 2000, 5000, 10000).forEach { c -> QuickChip(c.formatMoney()) { vm.applyQuick(c) } }
    }
    Spacer(Modifier.height(16.dp))
    Text("Cardholder (optional)", color = Ink3, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    Spacer(Modifier.height(8.dp))
    OutlinedTextField(
        value = ui.holderInput, onValueChange = vm::setHolder, modifier = Modifier.fillMaxWidth(),
        placeholder = { Text("Name on card", color = Mute2) },
        shape = RoundedCornerShape(12.dp), singleLine = true,
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = PaperSurf, focusedContainerColor = PaperSurf),
    )
    ui.error?.let {
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(Color(0xFFFEE2E2)).padding(12.dp)) {
            Text(it, color = Bad, fontWeight = FontWeight.Medium, fontSize = 13.sp)
        }
    }
    if (ui.amountCents > 0) {
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(PrimaryWash).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("New balance", color = Ink2, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text((ui.currentBalanceCents + ui.amountCents).formatMoneyWithCode(currency),
                color = Primary, fontWeight = FontWeight.Black, fontSize = 20.sp)
        }
    }
    Spacer(Modifier.height(14.dp))
    Box(
        Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(14.dp))
            .background(if (ui.canSubmit) Primary else Mute2)
            .clickable(enabled = ui.canSubmit, onClick = vm::submit),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (ui.processing) "Adding…"
            else "Add Credit" + if (ui.amountCents > 0) " · ${ui.amountCents.formatMoney()}" else "",
            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp,
        )
    }
}

@Composable
private fun LedgerRow(e: LedgerEntryDto, currency: String) {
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
        Spacer(Modifier.width(10.dp))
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
private fun QuickChip(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(PaperSurf)
            .border(1.dp, Color(0xFFE2E8F0), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(label, color = Ink2, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}
