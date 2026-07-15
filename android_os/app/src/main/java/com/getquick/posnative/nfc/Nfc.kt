package com.getquick.posnative.nfc

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.nfc.NfcAdapter
import android.nfc.Tag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import java.math.BigInteger

// ------------------------------------------------------------------
// Keyfob id conversion
// ------------------------------------------------------------------

/**
 * Convert a raw NFC tag id into the decimal "keyfob" id string the backend
 * already knows. This mirrors the legacy timelog SDK byte-for-byte so a wristband
 * that was enrolled there resolves to the same id here:
 *
 *   tag bytes -> uppercase hex -> reverse to little-endian
 *             -> parse base-16 BigInteger -> decimal string
 *             -> prepend a single '0' when shorter than 10 chars
 */
fun keyfobIdFromTagId(tagId: ByteArray): String {
    if (tagId.isEmpty()) return ""
    val hex = buildString { tagId.forEach { append("%02X".format(it)) } }
    val littleEndian = reverseHex(hex)
    val decimal = BigInteger(littleEndian, 16).toString()
    return if (decimal.length < 10) "0$decimal" else decimal
}

/** Reverse a hex string byte-wise (AABBCC -> CCBBAA). Matches the SDK. */
private fun reverseHex(originalHex: String): String {
    val lengthInBytes = originalHex.length / 2
    val chars = CharArray(lengthInBytes * 2)
    for (i in 0 until lengthInBytes) {
        val reversed = lengthInBytes - 1 - i
        chars[reversed * 2] = originalHex[i * 2]
        chars[reversed * 2 + 1] = originalHex[i * 2 + 1]
    }
    return String(chars)
}

// ------------------------------------------------------------------
// Compose reader
// ------------------------------------------------------------------

/** NFC availability for the current device. */
enum class NfcState { READY, DISABLED, UNSUPPORTED }

fun nfcState(ctx: Context): NfcState {
    val adapter = NfcAdapter.getDefaultAdapter(ctx) ?: return NfcState.UNSUPPORTED
    return if (adapter.isEnabled) NfcState.READY else NfcState.DISABLED
}

/**
 * Arms NFC reader mode while [active] is true and the host activity is composed.
 * On a successful read, [onTag] is invoked on the main thread with the keyfob id.
 * Reader mode is torn down automatically when [active] flips to false or the
 * composable leaves the tree.
 */
@Composable
fun NfcReaderEffect(
    active: Boolean,
    onTag: (String) -> Unit,
) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val latestOnTag by rememberUpdatedState(onTag)

    DisposableEffect(active, activity) {
        val adapter = if (activity != null) NfcAdapter.getDefaultAdapter(activity) else null
        if (!active || activity == null || adapter == null || !adapter.isEnabled) {
            onDispose { }
        } else {
            val callback = NfcAdapter.ReaderCallback { tag: Tag ->
                val id = keyfobIdFromTagId(tag.id)
                // Reader callbacks arrive on a binder thread — hop to the UI thread.
                activity.runOnUiThread { latestOnTag(id) }
            }
            val flags = NfcAdapter.FLAG_READER_NFC_A or
                NfcAdapter.FLAG_READER_NFC_B or
                NfcAdapter.FLAG_READER_NFC_F or
                NfcAdapter.FLAG_READER_NFC_V or
                NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK or
                NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS
            adapter.enableReaderMode(activity, callback, flags, null)
            onDispose { adapter.disableReaderMode(activity) }
        }
    }
}

/** Walk the ContextWrapper chain to find the hosting Activity. */
fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
