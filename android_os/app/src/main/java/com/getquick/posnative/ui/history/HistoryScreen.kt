package com.getquick.posnative.ui.history

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.AttachMoney
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Contactless
import androidx.compose.material.icons.outlined.Sync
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
import com.getquick.posnative.db.SaleEntity
import com.getquick.posnative.sl
import com.getquick.posnative.ui.theme.Bad
import com.getquick.posnative.ui.theme.Good
import com.getquick.posnative.ui.theme.Ink
import com.getquick.posnative.ui.theme.Ink2
import com.getquick.posnative.ui.theme.Ink3
import com.getquick.posnative.ui.theme.Mute
import com.getquick.posnative.ui.theme.Mute2
import com.getquick.posnative.ui.theme.Paper
import com.getquick.posnative.ui.theme.Paper2
import com.getquick.posnative.ui.theme.PaperSurf
import com.getquick.posnative.ui.theme.Primary
import com.getquick.posnative.ui.theme.PrimaryWash
import com.getquick.posnative.util.formatMoney
import com.getquick.posnative.util.formatMoneyWithCode
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

@Composable
fun HistoryScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val vm: HistoryVm = viewModel(factory = HistoryVm.Factory(ctx, ctx.sl))
    val ui by vm.ui.collectAsStateWithLifecycle()
    val currency by ctx.sl.session.currencyFlow.collectAsState(initial = "USD")

    Column(modifier = Modifier.fillMaxSize().background(Paper)) {
        // Top bar
        Row(
            modifier = Modifier.fillMaxWidth().background(PaperSurf)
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
            Text("Sales History", color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                modifier = Modifier.padding(end = 8.dp))
            IconButton(onClick = vm::retrySync) {
                Icon(
                    Icons.Outlined.Sync,
                    contentDescription = "Send saved sales now",
                    tint = if (ui.syncing) Primary else Mute,
                )
            }
        }

        // Period chips + summary card
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Period.entries.forEach { p ->
                    PeriodChip(label = p.label, active = ui.period == p, onClick = { vm.setPeriod(p) })
                }
            }
            Spacer(Modifier.height(12.dp))
            SummaryCard(
                count = ui.totals.count,
                gross = ui.totals.gross,
                cash = ui.totals.cash,
                tag = ui.totals.tag,
                currency = currency,
            )
        }

        // List
        if (ui.sales.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(40.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "No sales in this period yet.",
                    color = Mute, fontWeight = FontWeight.Medium,
                )
            }
        } else {
            LazyColumn(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    horizontal = 16.dp, vertical = 8.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(ui.sales, key = { it.id }) { s ->
                    SaleCard(
                        sale = s,
                        expanded = ui.expandedId == s.id,
                        lines = if (ui.expandedId == s.id) ui.expandedLines else emptyList(),
                        onToggle = { vm.toggle(s.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PeriodChip(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(34.dp)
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
            fontWeight = FontWeight.Medium, fontSize = 12.5.sp,
        )
    }
}

@Composable
private fun SummaryCard(count: Int, gross: Int, cash: Int, tag: Int, currency: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Ink)
            .padding(20.dp),
    ) {
        Column {
            Text(
                "GROSS",
                color = Color(0xFF94A3B8), fontSize = 10.sp, fontWeight = FontWeight.Bold,
                style = androidx.compose.ui.text.TextStyle(letterSpacing = 1.5.sp),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                gross.formatMoneyWithCode(currency),
                color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Black,
                style = androidx.compose.ui.text.TextStyle(letterSpacing = (-0.4).sp),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "$count transaction${if (count == 1) "" else "s"}",
                color = Color(0xFFCBD5E1), fontSize = 12.sp, fontWeight = FontWeight.Medium,
            )

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MiniStat(icon = Icons.Outlined.AttachMoney, label = "Cash", value = cash.formatMoney(),
                    modifier = Modifier.weight(1f))
                MiniStat(icon = Icons.Outlined.Contactless, label = "Tag", value = tag.formatMoney(),
                    modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun MiniStat(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .padding(12.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, tint = Color(0xFF94A3B8),
                    modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text(label, color = Color(0xFF94A3B8), fontSize = 11.sp, fontWeight = FontWeight.Medium)
            }
            Text(value, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
private fun SaleCard(
    sale: SaleEntity,
    expanded: Boolean,
    lines: List<com.getquick.posnative.db.SaleLineEntity>,
    onToggle: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(PaperSurf)
            .border(1.dp, Color(0xFFE2E8F0), RoundedCornerShape(12.dp))
            .clickable(onClick = onToggle),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Time block
            Column(modifier = Modifier.width(64.dp)) {
                Text(
                    formatTime(sale.clientCreatedAt),
                    color = Ink, fontWeight = FontWeight.Bold, fontSize = 14.sp,
                )
                Text(
                    formatDate(sale.clientCreatedAt),
                    color = Mute, fontWeight = FontWeight.Medium, fontSize = 10.sp,
                )
            }
            Spacer(Modifier.width(12.dp))

            // Body
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        sale.cashierName ?: "Cashier #${sale.userId}",
                        color = Ink2, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    )
                    Spacer(Modifier.width(8.dp))
                    PaymentTag(sale.paymentType)
                    val owed = sale.tabOwedAfterCents
                    if (owed != null && owed > 0) {
                        Spacer(Modifier.width(6.dp))
                        TabChip(owed)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Row {
                    Text(
                        sale.status.replaceFirstChar { it.uppercase() },
                        color = if (sale.status == "paid") Good else Bad,
                        fontWeight = FontWeight.Medium, fontSize = 11.sp,
                    )
                    Spacer(Modifier.width(8.dp))
                    if (!sale.synced) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.CloudOff,
                                contentDescription = null, tint = Bad,
                                modifier = Modifier.size(12.dp))
                            Spacer(Modifier.width(2.dp))
                            Text("Not sent yet", color = Bad,
                                fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            // Total
            Text(
                sale.totalCents.formatMoney(),
                color = Ink, fontWeight = FontWeight.Black, fontSize = 17.sp,
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Paper2)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (lines.isEmpty()) {
                    Text("No line items found.", color = Mute, fontSize = 12.sp)
                } else {
                    lines.forEach { line ->
                        Row {
                            Text(
                                "${line.qty} ×",
                                color = Mute, fontWeight = FontWeight.Medium,
                                fontSize = 13.sp,
                                modifier = Modifier.width(36.dp),
                            )
                            Text(
                                line.nameSnapshot,
                                color = Ink2, fontWeight = FontWeight.Medium, fontSize = 13.sp,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                line.lineTotalCents.formatMoney(),
                                color = Ink, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(Color(0xFFE2E8F0))
                    )
                    Row {
                        Text("Subtotal", color = Mute, fontSize = 12.sp,
                            modifier = Modifier.weight(1f))
                        Text(sale.subtotalCents.formatMoney(),
                            color = Ink2, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                    if (sale.taxCents > 0) {
                        Row {
                            Text("Tax", color = Mute, fontSize = 12.sp,
                                modifier = Modifier.weight(1f))
                            Text(sale.taxCents.formatMoney(), color = Ink2, fontSize = 12.sp)
                        }
                    }
                    if (sale.tipCents > 0) {
                        Row {
                            Text("Tip", color = Mute, fontSize = 12.sp,
                                modifier = Modifier.weight(1f))
                            Text(sale.tipCents.formatMoney(), color = Ink2, fontSize = 12.sp)
                        }
                    }
                    if (sale.cashReceivedCents != null) {
                        Row {
                            Text("Cash tendered", color = Mute, fontSize = 12.sp,
                                modifier = Modifier.weight(1f))
                            Text(sale.cashReceivedCents.formatMoney(), color = Ink2, fontSize = 12.sp)
                        }
                        Row {
                            Text("Change", color = Mute, fontSize = 12.sp,
                                modifier = Modifier.weight(1f))
                            Text((sale.cashChangeCents ?: 0).formatMoney(),
                                color = Ink2, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    Text(
                        "Ref ${sale.id.take(8)}…",
                        color = Mute, fontSize = 10.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PaymentTag(method: String) {
    val (color, label) = when (method) {
        "cash" -> Good to "CASH"
        "rfid" -> Primary to "TAG"
        else -> Mute to method.uppercase()
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(color.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text(label, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun TabChip(owedCents: Int) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(Bad.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Text("Open ticket · owes ${owedCents.formatMoney()}", color = Bad,
            fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

private fun formatTime(iso: String): String {
    return try {
        val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val out = SimpleDateFormat("HH:mm", Locale.US)
        out.format(parser.parse(iso) ?: return iso.take(5))
    } catch (e: Exception) { iso.take(5) }
}

private fun formatDate(iso: String): String {
    return try {
        val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val out = SimpleDateFormat("MMM d", Locale.US)
        out.format(parser.parse(iso) ?: return iso.take(10))
    } catch (e: Exception) { iso.take(10) }
}
