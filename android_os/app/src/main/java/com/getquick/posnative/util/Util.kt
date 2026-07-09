package com.getquick.posnative.util

import android.content.Context
import android.provider.Settings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToLong

// ---------- Money ----------

/** Format integer cents as "$1,234.56" (or with a custom symbol/prefix). */
fun Int.formatMoney(prefix: String = "$"): String {
    val whole = this / 100
    val frac = abs(this % 100)
    val wholeStr = whole.toLong().toString().reversed().chunked(3).joinToString(",").reversed()
    return "$prefix$wholeStr.${frac.toString().padStart(2, '0')}"
}

fun Long.formatMoney(prefix: String = "$"): String = this.toInt().formatMoney(prefix)

/** Map a currency code to the symbol to render (only the unusual ones — most use "$"). */
fun currencySymbol(code: String): String = when (code.uppercase()) {
    "GBP" -> "£"
    "EUR" -> "€"
    "JPY" -> "¥"
    else  -> "$"
}

/** "USD $1,234.56" — used on the checkout total + history summary where the code matters. */
fun Int.formatMoneyWithCode(currencyCode: String): String =
    "$currencyCode " + this.formatMoney(currencySymbol(currencyCode))

/** "32.50" string -> 3250 cents. Returns 0 if unparseable. */
fun dollarsToCents(s: String): Int {
    val cleaned = s.trim().replace(",", "")
    val d = cleaned.toDoubleOrNull() ?: return 0
    return (d * 100).roundToLong().toInt()
}

// ---------- UUID ----------

fun newUuid(): String = UUID.randomUUID().toString()

// ---------- Device ID (stable per install) ----------

private const val PREFS_DEVICE = "gq_device"
private const val KEY_DEVICE_ID = "device_id"

fun deviceId(ctx: Context): String {
    val prefs = ctx.applicationContext.getSharedPreferences(PREFS_DEVICE, Context.MODE_PRIVATE)
    val existing = prefs.getString(KEY_DEVICE_ID, null)
    if (existing != null) return existing
    val id = UUID.randomUUID().toString()
    prefs.edit().putString(KEY_DEVICE_ID, id).apply()
    return id
}

fun deviceLabel(ctx: Context): String {
    val name = Settings.Global.getString(ctx.contentResolver, "device_name")
        ?: Settings.Secure.getString(ctx.contentResolver, "bluetooth_name")
    return name ?: "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
}

// ---------- Time ----------

fun isoUtcNow(): String {
    val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
    fmt.timeZone = TimeZone.getTimeZone("UTC")
    return fmt.format(Date())
}
