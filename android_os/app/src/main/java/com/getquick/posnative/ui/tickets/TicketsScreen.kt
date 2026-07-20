package com.getquick.posnative.ui.tickets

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
import androidx.compose.material.icons.outlined.ArrowForward
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.getquick.posnative.api.OpenTicketDto
import com.getquick.posnative.sl
import com.getquick.posnative.ui.theme.Bad
import com.getquick.posnative.ui.theme.Ink
import com.getquick.posnative.ui.theme.Ink2
import com.getquick.posnative.ui.theme.Mute
import com.getquick.posnative.ui.theme.Mute2
import com.getquick.posnative.ui.theme.Paper
import com.getquick.posnative.ui.theme.Paper2
import com.getquick.posnative.ui.theme.PaperSurf
import com.getquick.posnative.ui.theme.Primary
import com.getquick.posnative.util.formatMoney

@Composable
fun TicketsScreen(
    onBack: () -> Unit,
    onOpenTicket: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val vm: TicketsVm = viewModel(factory = TicketsVm.Factory(ctx, ctx.sl))
    val ui by vm.ui.collectAsStateWithLifecycle()

    Column(modifier = Modifier.fillMaxSize().background(Paper)) {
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
            Column(horizontalAlignment = Alignment.End) {
                Text("Open Tickets", color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    if (ui.tickets.isEmpty()) "none open"
                    else "${ui.tickets.size} open · ${ui.totalOutstandingCents.formatMoney()} owed",
                    color = Mute, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                )
            }
            IconButton(onClick = vm::load) {
                Icon(Icons.Outlined.Sync, contentDescription = "Refresh",
                    tint = if (ui.loading) Primary else Mute)
            }
        }

        ui.error?.let {
            Box(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(8.dp)).background(Color(0xFFFEE2E2)).padding(12.dp),
            ) {
                Text(it, color = Bad, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }

        when {
            ui.tickets.isEmpty() && ui.loading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Primary)
                }
            }
            ui.tickets.isEmpty() -> {
                Box(
                    modifier = Modifier.fillMaxSize().padding(40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier.size(72.dp).clip(CircleShape).background(Paper2),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Outlined.ReceiptLong, contentDescription = null,
                                tint = Mute2, modifier = Modifier.size(32.dp))
                        }
                        Spacer(Modifier.height(16.dp))
                        Text("No open tickets", color = Ink2, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Charge a cart to a customer's tag to start one.",
                            color = Mute, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
            else -> {
                LazyColumn(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = 16.dp, vertical = 12.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(ui.tickets, key = { it.tag_uid }) { t ->
                        OpenTicketCard(ticket = t, onClick = { onOpenTicket(t.tag_uid) })
                    }
                }
            }
        }
    }
}

@Composable
private fun OpenTicketCard(ticket: OpenTicketDto, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val photoUrl by produceState<String?>(null, ticket.customer?.photo_url) {
        value = ctx.sl.accountRepo.imageUrl(ticket.customer?.photo_url)
    }
    val name = ticket.customer?.name ?: ticket.holder_name ?: "Tag ${ticket.tag_uid}"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PaperSurf)
            .border(1.dp, Color(0xFFE2E8F0), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(46.dp).clip(CircleShape).background(Primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            val url = photoUrl
            if (url != null) {
                AsyncImage(
                    model = url,
                    contentDescription = "Customer photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(46.dp).clip(CircleShape),
                )
            } else {
                Text(
                    name.firstOrNull()?.uppercase() ?: "?",
                    color = Primary, fontWeight = FontWeight.Black, fontSize = 18.sp,
                )
            }
        }
        Spacer(Modifier.width(14.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(name, color = Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Spacer(Modifier.height(2.dp))
            Text(
                "Tag ${ticket.tag_uid} · ${formatRelTime(ticket.updated_at)}",
                color = Mute, fontSize = 12.sp, fontWeight = FontWeight.Medium,
            )
        }

        Column(horizontalAlignment = Alignment.End) {
            Text("owes", color = Mute2, fontSize = 10.sp, fontWeight = FontWeight.Medium)
            Text(
                ticket.outstanding_cents.formatMoney(),
                color = Bad, fontWeight = FontWeight.Black, fontSize = 17.sp,
            )
        }
        Spacer(Modifier.width(6.dp))
        Icon(Icons.Outlined.ArrowForward, contentDescription = "Open", tint = Mute2,
            modifier = Modifier.size(18.dp))
    }
}

/** Endpoint sends ISO-8601 with a zone offset (e.g. 2026-07-17T11:15:10+00:00). */
private fun formatRelTime(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    return try {
        val ts = java.time.OffsetDateTime.parse(iso).toInstant().toEpochMilli()
        val diff = (System.currentTimeMillis() - ts) / 1000
        when {
            diff < 60     -> "just now"
            diff < 3600   -> "${diff / 60}m ago"
            diff < 86_400 -> "${diff / 3600}h ago"
            else          -> "${diff / 86_400}d ago"
        }
    } catch (e: Exception) { iso.take(16) }
}
