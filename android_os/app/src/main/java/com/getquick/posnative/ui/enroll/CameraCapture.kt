package com.getquick.posnative.ui.enroll

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.getquick.posnative.ui.theme.Bad
import com.getquick.posnative.ui.theme.Ink
import com.getquick.posnative.ui.theme.Mute
import com.getquick.posnative.ui.theme.Primary
import java.io.File
import java.io.FileOutputStream

/** Longest edge of the stored photo. A face at this size is plenty, and keeps the upload small. */
private const val MAX_EDGE_PX = 1000
private const val JPEG_QUALITY = 80

fun hasCameraPermission(ctx: Context): Boolean =
    ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

/**
 * Live camera preview with a shutter. Calls [onCaptured] with a downscaled JPEG in the
 * cache dir. Handles the runtime permission itself; if the staff member refuses, the
 * screen says so rather than showing a dead black rectangle.
 */
@Composable
fun CameraCapture(
    onCaptured: (File) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var granted by remember { mutableStateOf(hasCameraPermission(ctx)) }
    var denied by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var useFront by remember { mutableStateOf(false) }   // staff point the device at the customer

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        denied = !ok
    }
    LaunchedEffect(Unit) { if (!granted) permLauncher.launch(Manifest.permission.CAMERA) }

    if (!granted) {
        Column(
            modifier = modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (denied) "Camera access is off"
                else "Waiting for camera permission…",
                color = Ink, fontSize = 17.sp,
            )
            if (denied) {
                Text(
                    "A photo of the customer is required to create a profile. " +
                        "Enable Camera for GetQuick in Settings, then try again.",
                    color = Mute, fontSize = 14.sp, textAlign = TextAlign.Center,
                )
                Button(onClick = { denied = false; permLauncher.launch(Manifest.permission.CAMERA) }) {
                    Text("Ask again")
                }
                TextButton(onClick = onCancel) { Text("Back") }
            }
        }
        return
    }

    val imageCapture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
    }
    val previewView = remember { PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }

    // Rebind whenever the lens flips; unbind on the way out so the camera is released.
    DisposableEffect(useFront) {
        val providerFuture = ProcessCameraProvider.getInstance(ctx)
        val listener = Runnable {
            val provider = providerFuture.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            val selector =
                if (useFront) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            try {
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, selector, preview, imageCapture)
            } catch (t: Throwable) {
                error = "Could not open the camera: ${t.message}"
            }
        }
        providerFuture.addListener(listener, ContextCompat.getMainExecutor(ctx))
        onDispose { runCatching { providerFuture.get().unbindAll() } }
    }

    Column(modifier = modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(3f / 4f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.Black),
        ) {
            AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
            if (busy) {
                Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White)
                }
            }
        }

        error?.let {
            Text(it, color = Bad, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        }

        Row(
            Modifier.fillMaxWidth().padding(top = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onCancel) { Text("Cancel") }

            // Shutter: a plain filled circle, the way every camera app draws it.
            Box(
                Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(if (busy) Mute else Primary)
                    .clickable(enabled = !busy) {
                        busy = true; error = null
                        imageCapture.takeAndScale(ctx, useFront) { result ->
                            busy = false
                            result.fold(
                                onSuccess = onCaptured,
                                onFailure = { error = "Capture failed: ${it.message}" },
                            )
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(58.dp).clip(CircleShape).background(Color.White))
            }

            TextButton(onClick = { if (!busy) useFront = !useFront }) {
                Text(if (useFront) "Rear lens" else "Front lens", color = Primary)
            }
        }
    }
}

/** Take a picture, then downscale + re-encode it on a background thread. */
private fun ImageCapture.takeAndScale(
    ctx: Context,
    isFront: Boolean,
    onDone: (Result<File>) -> Unit,
) {
    val raw = File.createTempFile("enroll-raw", ".jpg", ctx.cacheDir)
    val opts = ImageCapture.OutputFileOptions.Builder(raw)
        .setMetadata(ImageCapture.Metadata().apply { isReversedHorizontal = isFront })
        .build()

    takePicture(opts, ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageSavedCallback {
        override fun onError(e: ImageCaptureException) {
            raw.delete()
            onDone(Result.failure(e))
        }

        override fun onImageSaved(output: ImageCapture.OutputFileResults) {
            val scaled = runCatching { downscaleJpeg(ctx, raw) }
            raw.delete()
            onDone(scaled)
        }
    })
}

/**
 * Decode at a sample size that lands just above [MAX_EDGE_PX], apply the EXIF rotation the
 * camera recorded, then re-encode as JPEG. Without the EXIF step, portraits upload sideways.
 */
private fun downscaleJpeg(ctx: Context, src: File): File {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(src.absolutePath, bounds)

    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_EDGE_PX) sample *= 2

    val decoded = BitmapFactory.decodeFile(src.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: throw IllegalStateException("Could not decode the captured image")

    val degrees = when (ExifInterface(src.absolutePath).getAttributeInt(
        ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL,
    )) {
        ExifInterface.ORIENTATION_ROTATE_90  -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    val upright =
        if (degrees == 0f) decoded
        else Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height,
            Matrix().apply { postRotate(degrees) }, true)

    val out = File.createTempFile("enroll", ".jpg", ctx.cacheDir)
    FileOutputStream(out).use { upright.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
    if (upright !== decoded) upright.recycle()
    decoded.recycle()
    return out
}
