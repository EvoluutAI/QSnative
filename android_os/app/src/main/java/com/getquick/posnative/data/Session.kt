package com.getquick.posnative.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.getquick.posnative.BuildConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "gq_session")

/**
 * Persists the bearer token, signed-in user, and the configurable backend URL.
 */
class SessionStore(private val ctx: Context) {

    private object K {
        val TOKEN     = stringPreferencesKey("token")
        val USER_ID   = intPreferencesKey("user_id")
        val USER_NAME = stringPreferencesKey("user_name")
        val USER_ROLE = stringPreferencesKey("user_role")
        val BASE_URL  = stringPreferencesKey("base_url")
        val CURRENCY  = stringPreferencesKey("currency")
        val BUSINESS  = stringPreferencesKey("business_name")
        val TOPUP_DENOMS = stringPreferencesKey("topup_denominations_cents")
        val CENTS_PER_POINT = intPreferencesKey("cents_per_point")
        val TAB_LIMIT = intPreferencesKey("tab_limit_cents")
        val POINTS_TENDER = booleanPreferencesKey("points_tender_enabled")
        val POINTS_PARTIAL = booleanPreferencesKey("points_partial_enabled")
    }

    companion object {
        val DEFAULT_DENOMS = listOf(500, 1000, 2500, 5000, 10000)  // $5 / $10 / $25 / $50 / $100
        const val DEFAULT_TAB_LIMIT = 20000  // $200 — matches the server's TAB_LIMIT_DEFAULT
        /** The strings a flag setting counts as on. Must stay identical to FLAG_TRUE in
         *  api/_settings.php — a mismatch shows the button for a call the server refuses. */
        val FLAG_TRUE = setOf("1", "true", "on", "yes")
    }

    val tokenFlow:    Flow<String?> = ctx.dataStore.data.map { it[K.TOKEN] }
    val userIdFlow:   Flow<Int?>    = ctx.dataStore.data.map { it[K.USER_ID] }
    val userNameFlow: Flow<String?> = ctx.dataStore.data.map { it[K.USER_NAME] }
    val userRoleFlow: Flow<String?> = ctx.dataStore.data.map { it[K.USER_ROLE] }

    val baseUrlFlow: Flow<String> = ctx.dataStore.data.map {
        it[K.BASE_URL] ?: BuildConfig.DEFAULT_BASE_URL
    }
    /** Currency code (e.g. "USD", "XCD"). Defaults to "USD" until the first catalog refresh. */
    val currencyFlow: Flow<String> = ctx.dataStore.data.map { it[K.CURRENCY] ?: "USD" }
    val businessNameFlow: Flow<String> = ctx.dataStore.data.map { it[K.BUSINESS] ?: "GetQuick" }

    /** Admin-configured top-up amounts (cents). Falls back to the default set until first sync. */
    val denominationsFlow: Flow<List<Int>> = ctx.dataStore.data.map { parseDenoms(it[K.TOPUP_DENOMS]) }

    /** Cents one loyalty point is worth at checkout. Defaults to 1 until the first catalog refresh. */
    val centsPerPointFlow: Flow<Int> = ctx.dataStore.data.map { (it[K.CENTS_PER_POINT] ?: 1).coerceAtLeast(1) }

    /** Max a customer may owe (the outstanding cap), in cents. Defaults to $200 until the first sync. */
    val tabLimitCentsFlow: Flow<Int> = ctx.dataStore.data.map { (it[K.TAB_LIMIT] ?: DEFAULT_TAB_LIMIT).coerceAtLeast(0) }

    /** May a sale be paid with the customer's coins? Off until a sync says otherwise — the
     *  server re-checks on every call, so defaulting to off only ever hides the button. */
    val pointsTenderEnabledFlow: Flow<Boolean> = ctx.dataStore.data.map { it[K.POINTS_TENDER] ?: false }

    /** May coins cover part of a sale, with the rest charged to the tag? Off = all-or-nothing. */
    val pointsPartialEnabledFlow: Flow<Boolean> = ctx.dataStore.data.map { it[K.POINTS_PARTIAL] ?: false }

    suspend fun token():  String? = tokenFlow.first()
    suspend fun userId(): Int     = userIdFlow.first() ?: 0
    suspend fun userName(): String = userNameFlow.first() ?: ""
    suspend fun baseUrl(): String =
        ctx.dataStore.data.map { it[K.BASE_URL] ?: BuildConfig.DEFAULT_BASE_URL }.first()
    suspend fun currency(): String = currencyFlow.first()
    suspend fun denominations(): List<Int> = denominationsFlow.first()
    suspend fun centsPerPoint(): Int = centsPerPointFlow.first()
    suspend fun tabLimitCents(): Int = tabLimitCentsFlow.first()
    suspend fun pointsTenderEnabled(): Boolean = pointsTenderEnabledFlow.first()
    suspend fun pointsPartialEnabled(): Boolean = pointsPartialEnabledFlow.first()

    private fun parseDenoms(csv: String?): List<Int> {
        if (csv.isNullOrBlank()) return DEFAULT_DENOMS
        val parsed = csv.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it > 0 }.distinct().sorted()
        return parsed.ifEmpty { DEFAULT_DENOMS }
    }

    private fun parseFlag(raw: String): Boolean = raw.trim().lowercase() in FLAG_TRUE

    suspend fun saveSession(token: String, userId: Int, userName: String, userRole: String) {
        ctx.dataStore.edit {
            it[K.TOKEN]     = token
            it[K.USER_ID]   = userId
            it[K.USER_NAME] = userName
            it[K.USER_ROLE] = userRole
        }
    }

    suspend fun setBaseUrl(url: String) {
        ctx.dataStore.edit { it[K.BASE_URL] = url }
    }

    suspend fun setDenominations(cents: List<Int>) {
        ctx.dataStore.edit { it[K.TOPUP_DENOMS] = cents.joinToString(",") }
    }

    suspend fun saveServerSettings(settings: Map<String, String>) {
        ctx.dataStore.edit { prefs ->
            settings["currency"]?.let      { prefs[K.CURRENCY] = it.uppercase() }
            settings["business_name"]?.let { prefs[K.BUSINESS] = it }
            settings["topup_denominations_cents"]?.let { prefs[K.TOPUP_DENOMS] = it }
            settings["cents_per_point"]?.toIntOrNull()?.let { prefs[K.CENTS_PER_POINT] = it.coerceAtLeast(1) }
            settings["tab_limit_cents"]?.toIntOrNull()?.let { prefs[K.TAB_LIMIT] = it.coerceAtLeast(0) }
            settings["points_tender_enabled"]?.let { prefs[K.POINTS_TENDER] = parseFlag(it) }
            settings["points_partial_enabled"]?.let { prefs[K.POINTS_PARTIAL] = parseFlag(it) }
        }
    }

    suspend fun clear() {
        ctx.dataStore.edit {
            it.remove(K.TOKEN)
            it.remove(K.USER_ID)
            it.remove(K.USER_NAME)
            it.remove(K.USER_ROLE)
        }
    }
}
