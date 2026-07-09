package com.getquick.posnative.api

import com.getquick.posnative.data.SessionStore
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query
import java.util.concurrent.TimeUnit

// ---------- DTOs ----------

@JsonClass(generateAdapter = true)
data class LoginRequest(
    val pin: String,
    val device_id: String,
    val device_name: String,
    val platform: String = "android",
    val app_version: String = "0.1.0",
)

@JsonClass(generateAdapter = true)
data class LoginResponse(
    val token: String,
    val expires_at: String,
    val user: UserDto,
)

@JsonClass(generateAdapter = true)
data class UserDto(val id: Int, val name: String, val role: String)

@JsonClass(generateAdapter = true)
data class CatalogResponse(
    val server_time: String?,
    val settings: Map<String, String> = emptyMap(),
    val tax_rates: List<TaxDto> = emptyList(),
    val categories: List<CategoryDto> = emptyList(),
    val items: List<ItemDto> = emptyList(),
    val modifier_groups: List<Any> = emptyList(),
    val modifier_options: List<Any> = emptyList(),
    val item_modifier_groups: List<Any> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class TaxDto(
    val id: Int, val name: String, val rate_bp: Int,
    val inclusive: Int = 0, val active: Int = 1,
)

@JsonClass(generateAdapter = true)
data class CategoryDto(
    val id: Int, val name: String,
    val sort_order: Int = 0, val active: Int = 1,
)

@JsonClass(generateAdapter = true)
data class ItemDto(
    val id: Int,
    val sku: String?,
    val barcode: String?,
    val name: String,
    val price_cents: Int,
    val tax_rate_id: Int?,
    val category_id: Int?,
    val image_url: String?,
    val quick_add: Int = 0,
    val sort_order: Int = 0,
    val active: Int = 1,
)

@JsonClass(generateAdapter = true)
data class SyncBatch(val transactions: List<TxDto>)

@JsonClass(generateAdapter = true)
data class TxDto(
    val id: String,
    val device_id: String,
    val user_id: Int,
    val status: String = "paid",
    val payment_type: String,
    val subtotal_cents: Int,
    val discount_cents: Int = 0,
    val tax_cents: Int = 0,
    val tip_cents: Int = 0,
    val total_cents: Int,
    val cash_received_cents: Int? = null,
    val cash_change_cents: Int? = null,
    val client_created_at: String,
    val notes: String? = null,
    val items: List<TxItemDto>,
)

@JsonClass(generateAdapter = true)
data class TxItemDto(
    val id: String,
    val item_id: Int?,
    val name_snapshot: String,
    val qty: Int,
    val unit_price_cents: Int,
    val line_discount_cents: Int = 0,
    val line_tax_cents: Int = 0,
    val line_total_cents: Int,
)

@JsonClass(generateAdapter = true)
data class SyncResponse(
    val accepted: List<String> = emptyList(),
    val rejected: List<Any>    = emptyList(),
    val server_time: String?,
)

@JsonClass(generateAdapter = true)
data class HealthResponse(
    val ok: Boolean,
    val db: Boolean? = null,
    val time_utc: String? = null,
    val currency: String? = null,
    val business: String? = null,
)

@JsonClass(generateAdapter = true)
data class ErrorResponse(val error: String, val detail: String? = null)

// ---------- Stored-value cards (RFID keyfob) ----------

@JsonClass(generateAdapter = true)
data class AccountDto(
    val found: Boolean = true,
    val keyfob: String,
    val holder_name: String? = null,
    val balance_cents: Int = 0,
    val active: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class TopUpRequest(
    val keyfob: String,
    val amount_cents: Int,
    val holder_name: String? = null,
    val note: String? = null,
)

@JsonClass(generateAdapter = true)
data class TopUpResponse(
    val ok: Boolean = true,
    val keyfob: String,
    val holder_name: String? = null,
    val amount_cents: Int,
    val balance_cents: Int,
)

@JsonClass(generateAdapter = true)
data class LedgerItemDto(val name: String, val qty: Int = 1, val total_cents: Int = 0)

@JsonClass(generateAdapter = true)
data class LedgerEntryDto(
    val id: Int,
    val type: String,                 // topup | charge | adjustment | refund
    val amount_cents: Int,            // signed: + credit, − spend
    val balance_after_cents: Int = 0,
    val created_at: String? = null,
    val note: String? = null,
    val items: List<LedgerItemDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class CardLedgerResponse(
    val keyfob: String,
    val found: Boolean = false,
    val holder_name: String? = null,
    val balance_cents: Int = 0,
    val entries: List<LedgerEntryDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class ChargeRequest(
    val keyfob: String,
    val amount_cents: Int,
    val transaction_id: String,
    val note: String? = null,
)

@JsonClass(generateAdapter = true)
data class ChargeResponse(
    val ok: Boolean,
    val keyfob: String? = null,
    val amount_cents: Int = 0,
    val balance_cents: Int = 0,
    val error: String? = null,      // "insufficient_funds" | "card_not_found" | "card_inactive"
    val already: Boolean = false,   // true if this sale was already charged
)

// ---------- Retrofit interface ----------

interface Api {
    @POST("auth/login.php")
    suspend fun login(@Body req: LoginRequest): LoginResponse

    @GET("catalog/index.php")
    suspend fun catalog(@Query("since") since: String? = null): CatalogResponse

    @POST("sync/transactions.php")
    suspend fun syncTransactions(@Body batch: SyncBatch): SyncResponse

    @GET("health.php")
    suspend fun health(): HealthResponse

    @GET("accounts/by_keyfob.php")
    suspend fun accountByKeyfob(@Query("keyfob") keyfob: String): AccountDto

    @GET("accounts/ledger.php")
    suspend fun cardLedger(@Query("keyfob") keyfob: String): CardLedgerResponse

    @POST("accounts/topup.php")
    suspend fun topUp(@Body req: TopUpRequest): TopUpResponse

    @POST("accounts/charge.php")
    suspend fun charge(@Body req: ChargeRequest): ChargeResponse

    @POST("auth/logout.php")
    suspend fun logout(): Map<String, Any?>
}

// ---------- HTTP client ----------

class ApiClient(private val session: SessionStore) {

    private val moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    /** Bearer-token interceptor that pulls fresh token from DataStore each request. */
    private val authInterceptor = Interceptor { chain: Interceptor.Chain ->
        val token = runBlocking { session.token() }
        val req: Request = chain.request().newBuilder().apply {
            if (!token.isNullOrEmpty()) header("Authorization", "Bearer $token")
            header("X-Client", "android/${"0.1.0"}")
        }.build()
        chain.proceed(req)
    }

    private val log = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BASIC
    }

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(authInterceptor)
        .addInterceptor(log)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    @Volatile private var cachedBaseUrl: String? = null
    @Volatile private var cachedApi: Api? = null

    suspend fun api(): Api {
        val current = session.baseUrl()
        val cached  = cachedApi
        if (cached != null && cachedBaseUrl == current) return cached

        val retrofit = Retrofit.Builder()
            .baseUrl(ensureTrailingSlash(current))
            .client(httpClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
        val a = retrofit.create(Api::class.java)
        cachedApi = a
        cachedBaseUrl = current
        return a
    }

    fun invalidate() {
        cachedApi = null
        cachedBaseUrl = null
    }

    private fun ensureTrailingSlash(s: String): String =
        if (s.endsWith("/")) s else "$s/"
}
