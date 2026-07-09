package com.getquick.posnative.data

import android.content.Context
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

    suspend fun token():  String? = tokenFlow.first()
    suspend fun userId(): Int     = userIdFlow.first() ?: 0
    suspend fun userName(): String = userNameFlow.first() ?: ""
    suspend fun baseUrl(): String =
        ctx.dataStore.data.map { it[K.BASE_URL] ?: BuildConfig.DEFAULT_BASE_URL }.first()
    suspend fun currency(): String = currencyFlow.first()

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

    suspend fun saveServerSettings(settings: Map<String, String>) {
        ctx.dataStore.edit { prefs ->
            settings["currency"]?.let      { prefs[K.CURRENCY] = it.uppercase() }
            settings["business_name"]?.let { prefs[K.BUSINESS] = it }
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
