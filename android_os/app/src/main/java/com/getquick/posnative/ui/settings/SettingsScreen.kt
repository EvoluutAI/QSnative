package com.getquick.posnative.ui.settings

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.getquick.posnative.sl
import com.getquick.posnative.ui.theme.Bad
import com.getquick.posnative.ui.theme.Good
import com.getquick.posnative.ui.theme.Ink
import com.getquick.posnative.ui.theme.Ink2
import com.getquick.posnative.ui.theme.Ink3
import com.getquick.posnative.ui.theme.Mute
import com.getquick.posnative.ui.theme.Paper
import com.getquick.posnative.ui.theme.Paper2
import com.getquick.posnative.ui.theme.PaperSurf
import com.getquick.posnative.ui.theme.Primary
import com.getquick.posnative.util.deviceId
import com.getquick.posnative.util.deviceLabel
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val sl = ctx.sl
    val scope = rememberCoroutineScope()

    val baseUrl by sl.session.baseUrlFlow.collectAsState(initial = "")
    var draft by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    var statusOk by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }

    LaunchedEffect(baseUrl) {
        if (draft.isEmpty() && baseUrl.isNotEmpty()) draft = baseUrl
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Paper)
    ) {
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
            Text("Settings", color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                modifier = Modifier.padding(end = 12.dp))
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Server URL section
            SectionTitle("Backend")
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PaperSurf)
                    .padding(16.dp),
            ) {
                Column {
                    Text(
                        "Server URL",
                        color = Ink3, fontWeight = FontWeight.SemiBold, fontSize = 12.sp,
                        style = androidx.compose.ui.text.TextStyle(letterSpacing = 1.sp),
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { draft = it.trim(); status = null },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        placeholder = { Text("http://10.0.2.2/QSnative/api/", color = Mute) },
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = Paper2,
                            focusedContainerColor = PaperSurf,
                        ),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Emulator: 10.0.2.2 maps to your Mac. Real device: use your Mac's LAN IP, e.g. http://192.168.1.34/QSnative/api/",
                        color = Mute,
                        fontSize = 11.5.sp,
                    )
                    Spacer(Modifier.height(12.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton(
                            label = "Save",
                            primary = true,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                scope.launch {
                                    sl.session.setBaseUrl(normalizeUrl(draft))
                                    sl.apiClient.invalidate()
                                    status = "Saved."
                                    statusOk = true
                                }
                            },
                        )
                        ActionButton(
                            label = if (checking) "Testing…" else "Test",
                            primary = false,
                            modifier = Modifier.weight(1f),
                            enabled = !checking,
                            onClick = {
                                scope.launch {
                                    checking = true
                                    status = null
                                    runCatching {
                                        sl.session.setBaseUrl(normalizeUrl(draft))
                                        sl.apiClient.invalidate()
                                        sl.apiClient.api().health()
                                    }
                                        .onSuccess {
                                            statusOk = it.ok
                                            status = if (it.ok)
                                                "Connected · ${it.business ?: "OK"} · ${it.currency ?: "?"}"
                                            else "Server reachable but reported not OK"
                                        }
                                        .onFailure {
                                            statusOk = false
                                            status = "Couldn't reach server: ${it.message}"
                                        }
                                    checking = false
                                }
                            },
                        )
                    }

                    if (status != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            status!!,
                            color = if (statusOk) Good else Bad,
                            fontWeight = FontWeight.Medium,
                            fontSize = 12.5.sp,
                        )
                    }
                }
            }

            // Device info
            SectionTitle("Device")
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(PaperSurf)
                    .padding(16.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    KeyVal("Device", deviceLabel(ctx))
                    KeyVal("Device ID", deviceId(ctx))
                    KeyVal("App Version", "0.1.0")
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(s: String) {
    Text(
        s.uppercase(),
        color = Ink3,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        style = androidx.compose.ui.text.TextStyle(letterSpacing = 1.5.sp),
    )
}

@Composable
private fun KeyVal(k: String, v: String) {
    Row {
        Text(k, color = Mute, fontWeight = FontWeight.Medium, fontSize = 13.sp,
            modifier = Modifier.weight(1f))
        Text(v, color = Ink2, fontWeight = FontWeight.Medium, fontSize = 13.sp)
    }
}

@Composable
private fun ActionButton(
    label: String,
    primary: Boolean,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (primary) Primary else PaperSurf)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (primary) Color.White else Ink,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
        )
    }
}

private fun normalizeUrl(s: String): String {
    var u = s.trim()
    if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://$u"
    if (!u.endsWith("/")) u = "$u/"
    return u
}
