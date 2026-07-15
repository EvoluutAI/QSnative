package com.getquick.posnative.ui.pos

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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Contactless
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Receipt
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.decode.SvgDecoder
import coil.request.ImageRequest
import com.getquick.posnative.db.ItemEntity
import com.getquick.posnative.nfc.NfcReaderEffect
import com.getquick.posnative.nfc.NfcState
import com.getquick.posnative.nfc.nfcState
import com.getquick.posnative.sl
import com.getquick.posnative.ui.theme.Bad
import com.getquick.posnative.ui.theme.Ink
import com.getquick.posnative.ui.theme.Ink2
import com.getquick.posnative.ui.theme.Mute
import com.getquick.posnative.ui.theme.Mute2
import com.getquick.posnative.ui.theme.Paper
import com.getquick.posnative.ui.theme.Paper2
import com.getquick.posnative.ui.theme.PaperSurf
import com.getquick.posnative.ui.theme.Good
import com.getquick.posnative.ui.theme.Primary
import com.getquick.posnative.ui.theme.PrimaryWash
import com.getquick.posnative.util.formatMoney
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PosScreen(
    onCheckout: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenTickets: () -> Unit,
    onOpenTopUp: () -> Unit,
    onSignedOut: () -> Unit,
    onEnroll: (String) -> Unit = {},
    enrolledKeyfob: String? = null,
    onEnrolledHandled: () -> Unit = {},
) {
    val ctx = LocalContext.current
    val vm: PosVm = viewModel(factory = PosVm.Factory(ctx, ctx.sl))
    val ui by vm.ui.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var showCart by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // Just enrolled a band from the park flow → park the ticket for that customer.
    LaunchedEffect(enrolledKeyfob) {
        enrolledKeyfob?.let { vm.parkAfterEnroll(it); onEnrolledHandled() }
    }

    // Read the customer's band only while the park dialog is waiting for a tap.
    val nfc = nfcState(ctx)
    NfcReaderEffect(
        active = ui.parkState is ParkState.AwaitingTap && nfc == NfcState.READY,
        onTag = vm::onParkKeyfob,
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Paper)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {

            TopBar(
                cashier = ui.cashier,
                ticketCount = ui.openTicketCount,
                onRefresh = { scope.launch { vm.refresh() } },
                onTickets = onOpenTickets,
                onHistory = onOpenHistory,
                onSettings = onOpenSettings,
                onTopUp = onOpenTopUp,
                onSignOut = { vm.signOut(onSignedOut) },
                refreshing = ui.refreshing,
            )

            // Active ticket banner
            if (ui.activeTicketName != null) {
                ActiveTicketBanner(
                    name = ui.activeTicketName!!,
                    onClear = vm::clearCart,
                )
            }

            SearchField(
                value = ui.search,
                onValueChange = vm::setSearch,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )

            CategoryChips(
                categories = ui.categories,
                selectedId = ui.selectedCategoryId,
                onSelect = vm::setCategory,
                modifier = Modifier.padding(horizontal = 14.dp),
            )

            Spacer(Modifier.height(8.dp))

            val filtered = remember(ui.items, ui.selectedCategoryId, ui.search) {
                val s = ui.search.trim()
                ui.items.filter { item ->
                    (ui.selectedCategoryId == null || item.categoryId == ui.selectedCategoryId)
                            && (s.isEmpty() || item.name.contains(s, ignoreCase = true)
                                || (item.sku?.contains(s, ignoreCase = true) == true))
                }
            }

            ui.error?.let {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFFFEE2E2))
                        .padding(10.dp),
                ) {
                    Text(it, color = Bad, fontSize = 12.5.sp)
                }
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = 12.dp, end = 12.dp, top = 4.dp, bottom = 100.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(filtered, key = { it.id }) { item ->
                    ItemTile(item = item, onTap = { vm.addToCart(item) })
                }
                if (filtered.isEmpty()) {
                    item(span = { GridItemSpan(2) }) {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(40.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("No items match.", color = Mute, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }

        // Floating cart pill
        if (vm.cartCount > 0) {
            CartPill(
                count = vm.cartCount,
                totalCents = vm.cartTotalCents,
                onClick = { showCart = true },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 22.dp, start = 18.dp, end = 18.dp)
                    .fillMaxWidth(),
            )
        }
    }

    // ---- Cart bottom sheet ----
    if (showCart) {
        ModalBottomSheet(
            onDismissRequest = { showCart = false },
            sheetState = sheetState,
            containerColor = PaperSurf,
        ) {
            CartSheet(
                ui = ui,
                onIncrement = { vm.changeQty(it, +1) },
                onDecrement = { vm.changeQty(it, -1) },
                onRemove = vm::removeLine,
                onClear = { vm.clearCart(); showCart = false },
                onPark = { showCart = false; vm.startPark() },
                onCheckout = {
                    vm.stashCartForCheckout()
                    showCart = false
                    onCheckout()
                },
            )
        }
    }

    // ---- Park-as-ticket: tap the customer's band (enroll if unregistered) ----
    ui.parkState?.let { state ->
        ParkDialog(
            state = state,
            onDismiss = vm::cancelPark,
            onCreateProfile = { keyfob -> vm.cancelPark(); onEnroll(keyfob) },
        )
    }

    // Brief "parked for X" confirmation.
    ui.parkedForName?.let { name ->
        LaunchedEffect(name) { kotlinx.coroutines.delay(1800); vm.clearParkedConfirmation() }
        ParkedToast(name)
    }
}

// ============================================================
// TOP BAR
// ============================================================

@Composable
private fun TopBar(
    cashier: String?,
    ticketCount: Int,
    onRefresh: () -> Unit,
    onTickets: () -> Unit,
    onHistory: () -> Unit,
    onSettings: () -> Unit,
    onTopUp: () -> Unit,
    onSignOut: () -> Unit,
    refreshing: Boolean,
) {
    var menuOpen by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(PaperSurf)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        // Left: logo + cashier
        Row(
            modifier = Modifier.align(Alignment.CenterStart),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Primary),
                contentAlignment = Alignment.Center,
            ) {
                Text("G", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Black)
            }
            if (!cashier.isNullOrBlank()) {
                Spacer(Modifier.width(10.dp))
                Text(cashier, color = Mute, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }

        // Right: tickets, history, overflow
        Row(
            modifier = Modifier.align(Alignment.CenterEnd),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                IconButton(onClick = onTickets) {
                    Icon(Icons.Outlined.ReceiptLong, contentDescription = "Tickets", tint = Mute)
                }
                if (ticketCount > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 6.dp, end = 4.dp)
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(Bad),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (ticketCount > 9) "9+" else ticketCount.toString(),
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                }
            }

            IconButton(onClick = onHistory) {
                Icon(Icons.Outlined.History, contentDescription = "Sales History", tint = Mute)
            }

            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "More", tint = Mute)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(if (refreshing) "Refreshing…" else "Refresh catalog") },
                        onClick = { menuOpen = false; onRefresh() },
                        leadingIcon = { Icon(Icons.Outlined.Refresh, null) },
                    )
                    DropdownMenuItem(
                        text = { Text("Top up wristband") },
                        onClick = { menuOpen = false; onTopUp() },
                        leadingIcon = { Icon(Icons.Outlined.Contactless, null) },
                    )
                    DropdownMenuItem(
                        text = { Text("Settings") },
                        onClick = { menuOpen = false; onSettings() },
                        leadingIcon = { Icon(Icons.Outlined.Settings, null) },
                    )
                    DropdownMenuItem(
                        text = { Text("Sign out", color = Bad) },
                        onClick = { menuOpen = false; onSignOut() },
                        leadingIcon = { Icon(Icons.Outlined.Logout, null, tint = Bad) },
                    )
                }
            }
        }

        // Center: green Top-up (tap). Drawn last so it always sits on top, dead-center.
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(42.dp)
                .clip(CircleShape)
                .background(Good)
                .clickable(onClick = onTopUp),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.Contactless, contentDescription = "Top up wristband",
                tint = Color.White, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun ActiveTicketBanner(name: String, onClear: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(PrimaryWash)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.ReceiptLong, contentDescription = null, tint = Primary)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "Resumed Ticket",
                color = Mute,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                style = androidx.compose.ui.text.TextStyle(letterSpacing = 1.sp),
            )
            Text(name, color = Primary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        TextButton(onClick = onClear) {
            Text("Clear", color = Mute, fontWeight = FontWeight.Medium, fontSize = 12.sp)
        }
    }
}

// ============================================================
// SEARCH / CHIPS / TILES
// ============================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier,
        singleLine = true,
        leadingIcon = { Icon(Icons.Outlined.Search, null, tint = Mute) },
        placeholder = { Text("Search items, SKU…", color = Mute2) },
        shape = RoundedCornerShape(12.dp),
        keyboardOptions = KeyboardOptions(),
        colors = OutlinedTextFieldDefaults.colors(
            unfocusedContainerColor = PaperSurf,
            focusedContainerColor = PaperSurf,
            unfocusedBorderColor = Color(0xFFE2E8F0),
            focusedBorderColor = Primary,
        ),
    )
}

@Composable
private fun CategoryChips(
    categories: List<com.getquick.posnative.db.CategoryEntity>,
    selectedId: Int?,
    onSelect: (Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Chip(label = "All", active = selectedId == null, onClick = { onSelect(null) })
        }
        items(categories, key = { it.id }) { c ->
            Chip(label = c.name, active = selectedId == c.id, onClick = { onSelect(c.id) })
        }
    }
}

@Composable
private fun Chip(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (active) Primary else PaperSurf)
            .border(1.dp, if (active) Primary else Color(0xFFE2E8F0), RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (active) Color.White else Ink2,
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun ItemTile(item: ItemEntity, onTap: () -> Unit) {
    val ctx = LocalContext.current
    // Resolve against the server the app is actually pointed at (DataStore), not the
    // compile-time DEFAULT_BASE_URL — that constant goes stale the moment the LAN IP moves.
    val resolvedUrl by produceState<String?>(null, item.imageUrl) {
        value = ctx.sl.accountRepo.imageUrl(item.imageUrl)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PaperSurf)
            .border(1.dp, Color(0xFFE2E8F0), RoundedCornerShape(14.dp))
            .clickable(onClick = onTap),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(124.dp)
                    .background(Paper2)
            ) {
                if (resolvedUrl != null) {
                    AsyncImage(
                        model = ImageRequest.Builder(ctx)
                            .data(resolvedUrl)
                            .decoderFactory(SvgDecoder.Factory())
                            .crossfade(true)
                            .build(),
                        contentDescription = item.name,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = item.name.firstOrNull()?.uppercase() ?: "·",
                            color = Mute2, fontSize = 36.sp, fontWeight = FontWeight.Black,
                        )
                    }
                }
            }
            Column(modifier = Modifier.padding(12.dp)) {
                Text(
                    item.name,
                    color = Ink,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    item.priceCents.formatMoney(),
                    color = Primary, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                )
            }
        }
    }
}

// ============================================================
// CART PILL + SHEET
// ============================================================

@Composable
private fun CartPill(
    count: Int,
    totalCents: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Primary)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.ShoppingBag, contentDescription = null, tint = Color.White)
        }
        Spacer(Modifier.width(10.dp))
        Text(
            "$count item${if (count == 1) "" else "s"}",
            color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
            modifier = Modifier.weight(1f),
        )
        Text(
            totalCents.formatMoney(),
            color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp,
        )
    }
}

@Composable
private fun CartSheet(
    ui: PosUi,
    onIncrement: (Int) -> Unit,
    onDecrement: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onClear: () -> Unit,
    onPark: () -> Unit,
    onCheckout: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Cart", color = Ink, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                if (ui.activeTicketName != null) {
                    Text(
                        "Ticket · ${ui.activeTicketName}",
                        color = Primary, fontWeight = FontWeight.Medium, fontSize = 12.sp,
                    )
                }
            }
            if (ui.cart.isNotEmpty()) {
                Text(
                    "Clear all",
                    color = Bad,
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp,
                    modifier = Modifier.clickable { onClear() },
                )
            }
        }
        Spacer(Modifier.height(8.dp))

        if (ui.cart.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().height(120.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("Cart is empty", color = Mute, fontWeight = FontWeight.Medium)
            }
        } else {
            LazyColumn(
                modifier = Modifier.heightIn(max = 320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(ui.cart, key = { it.itemId }) { line ->
                    CartLineRow(
                        line = line,
                        onIncrement = { onIncrement(line.itemId) },
                        onDecrement = { onDecrement(line.itemId) },
                        onRemove = { onRemove(line.itemId) },
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        val subtotal = ui.cart.sumOf { it.lineTotalCents }
        Row(modifier = Modifier.fillMaxWidth()) {
            Text("Subtotal", color = Mute, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(subtotal.formatMoney(), color = Ink, fontWeight = FontWeight.SemiBold)
        }
        Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text("Tax", color = Mute, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text("$0.00", color = Ink, fontWeight = FontWeight.SemiBold)
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Total", color = Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                modifier = Modifier.weight(1f))
            Text(subtotal.formatMoney(), color = Ink, fontWeight = FontWeight.Black, fontSize = 22.sp)
        }

        Spacer(Modifier.height(14.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // Park (secondary)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(PaperSurf)
                    .border(1.dp, Color(0xFFE2E8F0), RoundedCornerShape(12.dp))
                    .clickable(enabled = ui.cart.isNotEmpty(), onClick = onPark),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Save, contentDescription = null, tint = Ink2)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (ui.activeTicketId != null) "Update Ticket" else "Park",
                        color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                    )
                }
            }

            // Checkout (primary)
            Box(
                modifier = Modifier
                    .weight(2f)
                    .height(54.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (ui.cart.isEmpty()) Mute2 else Primary)
                    .clickable(enabled = ui.cart.isNotEmpty(), onClick = onCheckout),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Checkout · ${subtotal.formatMoney()}",
                    color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp,
                )
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun CartLineRow(
    line: CartLine,
    onIncrement: () -> Unit,
    onDecrement: () -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Paper2)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(line.name, color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text("${line.unitPriceCents.formatMoney()} ea", color = Mute, fontSize = 12.sp)
        }
        QtyStepper(qty = line.qty, onMinus = onDecrement, onPlus = onIncrement)
        Spacer(Modifier.width(8.dp))
        Text(
            line.lineTotalCents.formatMoney(),
            color = Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp,
        )
        IconButton(onClick = onRemove) {
            Icon(Icons.Outlined.Close, contentDescription = "Remove", tint = Mute2)
        }
    }
}

@Composable
private fun QtyStepper(qty: Int, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .border(1.dp, Color(0xFFE2E8F0), RoundedCornerShape(8.dp)),
    ) {
        IconButton(onClick = onMinus, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Outlined.Remove, contentDescription = "Decrease", tint = Ink)
        }
        Text(
            qty.toString(),
            color = Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp,
            modifier = Modifier.width(28.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
        IconButton(onClick = onPlus, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Outlined.Add, contentDescription = "Increase", tint = Ink)
        }
    }
}

// ============================================================
// PARK DIALOG
// ============================================================

@Composable
private fun ParkDialog(
    state: ParkState,
    onDismiss: () -> Unit,
    onCreateProfile: (String) -> Unit,
) {
    val unidentified = state as? ParkState.Unidentified
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (unidentified != null) "Band not registered" else "Park as Ticket",
                fontWeight = FontWeight.Bold)
        },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                when (state) {
                    ParkState.AwaitingTap -> {
                        Box(
                            modifier = Modifier.size(84.dp).clip(CircleShape).background(PrimaryWash),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Outlined.Contactless, contentDescription = null, tint = Primary,
                                modifier = Modifier.size(44.dp))
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("Tap the customer's band to park this ticket for them.",
                            color = Mute, fontSize = 13.sp, textAlign = TextAlign.Center)
                    }
                    ParkState.Looking -> {
                        Spacer(Modifier.height(8.dp))
                        CircularProgressIndicator(color = Primary)
                        Spacer(Modifier.height(16.dp))
                        Text("Reading band…", color = Mute, fontSize = 13.sp)
                    }
                    is ParkState.Unidentified -> {
                        Text(
                            "Keyfob ${state.keyfob} has no profile. Create one to park a ticket for this customer.",
                            color = Mute, fontSize = 13.sp, textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (unidentified != null) {
                TextButton(onClick = { onCreateProfile(unidentified.keyfob) }) {
                    Text("Create profile", fontWeight = FontWeight.Bold, color = Primary)
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Mute) } },
        containerColor = PaperSurf,
    )
}

@Composable
private fun ParkedToast(name: String) {
    Box(Modifier.fillMaxSize().padding(bottom = 28.dp), contentAlignment = Alignment.BottomCenter) {
        Box(
            Modifier.clip(RoundedCornerShape(999.dp)).background(Ink).padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Text("Parked ticket for $name", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
