package com.getquick.posnative.ui.enroll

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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.getquick.posnative.sl
import com.getquick.posnative.ui.theme.Bad
import com.getquick.posnative.ui.theme.Good
import com.getquick.posnative.ui.theme.Ink
import com.getquick.posnative.ui.theme.Ink3
import com.getquick.posnative.ui.theme.Mute
import com.getquick.posnative.ui.theme.Paper
import com.getquick.posnative.ui.theme.PaperSurf
import com.getquick.posnative.ui.theme.Primary
import com.getquick.posnative.ui.theme.PrimaryWash

/**
 * Enroll a customer against a tapped keyfob: details → photo → confirm.
 * [onEnrolled] fires once the profile exists, so the caller can reload the wristband.
 */
@Composable
fun EnrollScreen(
    keyfob: String,
    onBack: () -> Unit,
    onEnrolled: () -> Unit,
) {
    val ctx = LocalContext.current
    val vm: EnrollVm = viewModel(factory = EnrollVm.Factory(ctx, ctx.sl, keyfob))
    val ui by vm.ui.collectAsStateWithLifecycle()

    // Hand control back to the top-up screen once the profile is created.
    LaunchedEffect(ui.created) { if (ui.created != null) onEnrolled() }

    Column(Modifier.fillMaxSize().background(Paper)) {
        Row(
            modifier = Modifier.fillMaxWidth().background(PaperSurf).padding(horizontal = 4.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { if (ui.step == EnrollStep.DETAILS) onBack() else vm.toDetails() },
                modifier = Modifier.clip(CircleShape).background(Color(0xFFD5DEE8)),
            ) {
                Icon(Icons.Outlined.ArrowBack, contentDescription = "Back", tint = Ink)
            }
            Spacer(Modifier.weight(1f))
            Text(
                "New Customer", color = Ink, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                modifier = Modifier.padding(end = 12.dp),
            )
        }

        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp).verticalScroll(rememberScrollState())) {
            Spacer(Modifier.height(14.dp))
            KeyfobChip(keyfob)
            Spacer(Modifier.height(18.dp))

            when (ui.step) {
                EnrollStep.DETAILS -> DetailsStep(ui, vm)
                EnrollStep.PHOTO -> CameraCapture(
                    onCaptured = vm::onPhotoCaptured,
                    onCancel = vm::toDetails,
                )
                EnrollStep.CONFIRM -> ConfirmStep(ui, vm)
            }

            ui.error?.let {
                Spacer(Modifier.height(14.dp))
                Text(it, color = Bad, fontSize = 13.sp)
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun KeyfobChip(keyfob: String) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(PrimaryWash)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("KEYFOB", color = Mute, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.size(8.dp))
        Text(keyfob, color = Primary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun DetailsStep(ui: EnrollUi, vm: EnrollVm) {
    Text("Who is this wristband for?", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(4.dp))
    Text("You'll take their photo next.", color = Mute, fontSize = 13.sp)
    Spacer(Modifier.height(18.dp))

    OutlinedTextField(
        value = ui.name, onValueChange = vm::setName,
        label = { Text("Full name") }, singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
        value = ui.email, onValueChange = vm::setEmail,
        label = { Text("Email (optional)") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(12.dp))
    OutlinedTextField(
        value = ui.phone, onValueChange = vm::setPhone,
        label = { Text("Phone (optional)") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(16.dp))
    // Consent captured at the counter — staff ask the guest before ticking this.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(PrimaryWash)
            .clickable { vm.setContactable(!ui.contactable) }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = ui.contactable, onCheckedChange = vm::setContactable)
        Spacer(Modifier.width(6.dp))
        Column {
            Text("OK to send event updates", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text("Texts / emails about what's on at the venue", color = Mute, fontSize = 12.sp)
        }
    }
    Spacer(Modifier.height(22.dp))
    Button(
        onClick = vm::toPhoto,
        enabled = ui.nameOk,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Primary),
    ) { Text("Take photo", fontSize = 16.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun ConfirmStep(ui: EnrollUi, vm: EnrollVm) {
    Text("Looks right?", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(16.dp))

    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(96.dp).clip(CircleShape).background(Color(0xFFE2E8F0))) {
            AsyncImage(
                model = ui.photo,
                contentDescription = "Customer photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.size(16.dp))
        Column {
            Text(ui.name.trim(), color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (ui.email.isNotBlank()) Text(ui.email.trim(), color = Ink3, fontSize = 13.sp)
            if (ui.phone.isNotBlank()) Text(ui.phone.trim(), color = Ink3, fontSize = 13.sp)
        }
    }

    Spacer(Modifier.height(22.dp))
    Button(
        onClick = vm::submit,
        enabled = ui.canSubmit,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        colors = ButtonDefaults.buttonColors(containerColor = Good),
    ) {
        if (ui.submitting) {
            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Color.White)
            Spacer(Modifier.size(8.dp))
            Text("Create profile", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        TextButton(onClick = vm::retakePhoto, enabled = !ui.submitting) { Text("Retake photo") }
    }
}
