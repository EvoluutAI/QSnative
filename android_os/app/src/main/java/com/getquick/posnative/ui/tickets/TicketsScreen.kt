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
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.getquick.posnative.db.TicketEntity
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
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

@Composable
fun TicketsScreen(
    onBack: () -> Unit,
    onResumed: () -> Unit,
) {
    val ctx = LocalContext.current
    val vm: TicketsVm = viewModel(factory = TicketsVm.Factory(ctx, ctx.sl))
    val ui by vm.ui.collectAsStateWithLifecycle()

    var deleteTarget by remember { mutableStateOf<TicketEntity?>(null) }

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
            Column(
                modifier = Modifier.padding(end = 12.dp),
                horizontalAlignment = Alignment.End,
            ) {
                Text("Open Tickets", color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    "${ui.tickets.size} parked",
                    color = Mute, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                )
            }
        }

        if (ui.tickets.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize().padding(40.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(Paper2),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Outlined.ReceiptLong, contentDescription = null,
                            tint = Mute2, modifier = Modifier.size(32.dp),
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("No open tickets", color = Ink2, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Park a cart from the POS to save it here.",
                        color = Mute, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    )
                }
            }
        } else {
            LazyColumn(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    horizontal = 16.dp, vertical = 12.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(ui.tickets, key = { it.id }) { t ->
                    TicketCard(
                        ticket = t,
                        onResume = { vm.resume(t.id, onResumed) },
                        onDelete = { deleteTarget = t },
                    )
                }
            }
        }
    }

    deleteTarget?.let { t ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Discard ticket?", fontWeight = FontWeight.Bold) },
            text = { Text("This will permanently remove “${t.name}” and its items.") },
            confirmButton = {
                TextButton(onClick = { vm.delete(t.id); deleteTarget = null }) {
                    Text("Discard", color = Bad, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel", color = Mute)
                }
            },
            containerColor = PaperSurf,
        )
    }
}

@Composable
private fun TicketCard(
    ticket: TicketEntity,
    onResume: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(PaperSurf)
            .border(1.dp, Color(0xFFE2E8F0), RoundedCornerShape(14.dp)),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .background(Primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    ticket.name.firstOrNull()?.uppercase() ?: "?",
                    color = Primary,
                    fontWeight = FontWeight.Black,
                    fontSize = 18.sp,
                )
            }
            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(ticket.name, color = Ink, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(Modifier.height(2.dp))
                Text(
                    "Opened ${formatRelTime(ticket.createdAt)}",
                    color = Mute, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    ticket.totalCents.formatMoney(),
                    color = Ink, fontWeight = FontWeight.Black, fontSize = 17.sp,
                )
                Text(
                    "subtotal", color = Mute2, fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        Row(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .weight(3f)
                    .height(46.dp)
                    .background(Primary)
                    .clickable(onClick = onResume),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Resume",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Outlined.ArrowForward,
                        contentDescription = null, tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp)
                    .background(Color(0xFFFEF2F2))
                    .clickable(onClick = onDelete),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete", tint = Bad)
            }
        }
    }
}

private fun formatRelTime(iso: String): String {
    return try {
        val parser = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val ts = parser.parse(iso)?.time ?: return iso
        val diff = (System.currentTimeMillis() - ts) / 1000
        when {
            diff < 60        -> "just now"
            diff < 3600      -> "${diff / 60}m ago"
            diff < 86_400    -> "${diff / 3600}h ago"
            else             -> "${diff / 86_400}d ago"
        }
    } catch (e: Exception) { iso.take(16) }
}
