package com.getquick.posnative.api

import com.getquick.posnative.data.SessionStore
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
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
    val activities: List<ActivityDto> = emptyList(),
    val rewards: List<RewardDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class ActivityDto(
    val id: Int, val name: String, val points_value: Int = 0,
    val active: Int = 1, val sort_order: Int = 0,
)

@JsonClass(generateAdapter = true)
data class RewardDto(
    val id: Int, val name: String, val points_cost: Int = 0,
    val active: Int = 1, val sort_order: Int = 0,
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

// ---------- Sync (what-changed poll) ----------

@JsonClass(generateAdapter = true)
data class SyncVersions(
    val catalog: String? = null,
    val customers: String? = null,
    val accounts: String? = null,
    val staff: String? = null,
)

@JsonClass(generateAdapter = true)
data class SyncVersionResponse(
    val server_time: String? = null,
    val versions: SyncVersions = SyncVersions(),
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
    val points_spent: Int? = null,        // coins the customer put toward this sale
    val points_value_cents: Int? = null,  // what those coins were worth at the time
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

// ---------- Customer profiles ----------

/** The profile bound to a tag. Null on an account means the tag has no profile yet. */
@JsonClass(generateAdapter = true)
data class CustomerDto(
    val id: Int,
    val name: String,
    val photo_url: String? = null,
    val email: String? = null,
    val phone: String? = null,
    val active: Boolean = true,
    val contactable: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class EnrollAccountDto(
    val tag_uid: String,
    val balance_cents: Int = 0,
    val active: Boolean = true,
)

@JsonClass(generateAdapter = true)
data class EnrollResponse(
    val ok: Boolean = true,
    val customer: CustomerDto,
    val account: EnrollAccountDto,
)

/** One row in the "Assign to Customer" picker. has_tag = already holds an active tag. */
@JsonClass(generateAdapter = true)
data class CustomerListItem(
    val id: Int,
    val name: String,
    val phone: String? = null,
    val has_tag: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class CustomerListResponse(
    val customers: List<CustomerListItem> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class AssignRequest(
    val tag_uid: String,
    val customer_id: Int,
)

@JsonClass(generateAdapter = true)
data class AssignResponse(
    val ok: Boolean = false,
    val customer: CustomerDto? = null,
    val error: String? = null,   // "tag_taken" | "customer_already_has_tag" | "customer_not_found"
)

// ---------- Settings ----------

@JsonClass(generateAdapter = true)
data class SettingsUpdateRequest(val topup_denominations_cents: List<Int>)

@JsonClass(generateAdapter = true)
data class SettingsUpdateResponse(
    val ok: Boolean = true,
    val topup_denominations_cents: List<Int> = emptyList(),
)

// ---------- Stored-value tags (RFID tag) ----------

@JsonClass(generateAdapter = true)
data class AccountDto(
    val found: Boolean = true,
    val tag_uid: String,
    val holder_name: String? = null,
    val balance_cents: Int = 0,
    val points_balance: Int = 0,      // loyalty points on the tag
    val outstanding_cents: Int = 0,   // > 0 when the tag is running a tab (owes)
    val active: Boolean = true,
    val customer: CustomerDto? = null,
)

@JsonClass(generateAdapter = true)
data class TopUpRequest(
    val tag_uid: String,
    val amount_cents: Int,
    val holder_name: String? = null,
    val note: String? = null,
)

@JsonClass(generateAdapter = true)
data class TopUpResponse(
    val ok: Boolean = true,
    val tag_uid: String,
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
data class PointsEntryDto(
    val id: Int,
    val type: String,                 // earn | redeem | spend | adjustment
    val points_delta: Int,            // signed: + earned, − redeemed
    val points_after: Int = 0,
    val label: String? = null,        // activity or reward name (or note)
    val staff: String? = null,
    val created_at: String? = null,
)

@JsonClass(generateAdapter = true)
data class TagLedgerResponse(
    val tag_uid: String,
    val found: Boolean = false,
    val holder_name: String? = null,
    val balance_cents: Int = 0,
    val points_balance: Int = 0,      // loyalty points on the tag
    val outstanding_cents: Int = 0,   // > 0 when the tag is running a tab (owes)
    val total_entries: Int = 0,       // full activity count; entries[] may be a slice
    val customer: CustomerDto? = null,
    val entries: List<LedgerEntryDto> = emptyList(),
    val points_entries: List<PointsEntryDto> = emptyList(),  // loyalty history (earn/redeem/adjust)
    val total_points_entries: Int = 0,                       // full points count (slice cap 200)
)

// ---------- Open tickets (server-backed unpaid tabs) ----------

/** One customer's open ticket — a tag running a tab. outstanding_cents is what they owe. */
@JsonClass(generateAdapter = true)
data class OpenTicketDto(
    val tag_uid: String,
    val customer: CustomerDto? = null,
    val holder_name: String? = null,
    val outstanding_cents: Int = 0,
    val updated_at: String? = null,
)

@JsonClass(generateAdapter = true)
data class OpenTicketsResponse(
    val open_tickets: List<OpenTicketDto> = emptyList(),
    val count: Int = 0,
    val total_outstanding_cents: Int = 0,
)

// ---------- Loyalty points ----------

@JsonClass(generateAdapter = true)
data class EarnRequest(
    val tag_uid: String,
    val activity_id: Int,
    val note: String? = null,
)

@JsonClass(generateAdapter = true)
data class EarnResponse(
    val ok: Boolean = false,
    val tag_uid: String? = null,
    val activity_id: Int = 0,
    val activity_name: String? = null,
    val points_awarded: Int = 0,
    val points_balance: Int = 0,
    val error: String? = null,        // "activity_not_found" | "activity_inactive"
)

@JsonClass(generateAdapter = true)
data class RedeemRequest(
    val tag_uid: String,
    val reward_id: Int,
    val note: String? = null,
)

@JsonClass(generateAdapter = true)
data class RedeemResponse(
    val ok: Boolean = false,
    val tag_uid: String? = null,
    val reward_id: Int = 0,
    val reward_name: String? = null,
    val points_spent: Int = 0,
    val points_balance: Int = 0,
    val error: String? = null,        // "reward_not_found" | "reward_inactive" | "insufficient_points"
)

@JsonClass(generateAdapter = true)
data class SpendPointsRequest(
    val tag_uid: String,
    val points: Int,
    val transaction_id: String,
    val total_cents: Int,             // full sale total — lets the server police the split rules
    val note: String? = null,
)

@JsonClass(generateAdapter = true)
data class SpendPointsResponse(
    val ok: Boolean = false,
    val already: Boolean = false,
    val tag_uid: String? = null,
    val points_spent: Int = 0,
    val points_balance: Int = 0,
    val value_cents: Int = 0,         // cash value applied to the sale
    val cents_per_point: Int? = null, // rate the server used (omitted on a decline)
    val points_required: Int? = null, // points needed to cover the sale, on a decline that says so
    val transaction_id: String? = null,
    val error: String? = null,        // "tag_not_found" | "tag_inactive" | "insufficient_points"
                                      // | "partial_not_allowed" | "points_exceed_total"
)

@JsonClass(generateAdapter = true)
data class ChargeRequest(
    val tag_uid: String,
    val amount_cents: Int,
    val transaction_id: String,
    val note: String? = null,
)

@JsonClass(generateAdapter = true)
data class VoidRequest(
    val tag_uid: String,
    val ledger_id: Int,
    val reason: String? = null,
)

@JsonClass(generateAdapter = true)
data class VoidResponse(
    val ok: Boolean = false,
    val already: Boolean = false,
    val amount_cents: Int = 0,
    val balance_cents: Int = 0,
    val outstanding_cents: Int = 0,
)

@JsonClass(generateAdapter = true)
data class ChargeResponse(
    val ok: Boolean,
    val tag_uid: String? = null,
    val amount_cents: Int = 0,
    val balance_cents: Int = 0,
    val error: String? = null,      // "insufficient_funds" | "tag_not_found" | "tag_inactive"
    val already: Boolean = false,   // true if this sale was already charged
)

// ---------- Retrofit interface ----------

interface Api {
    @POST("auth/login.php")
    suspend fun login(@Body req: LoginRequest): LoginResponse

    @GET("catalog/index.php")
    suspend fun catalog(@Query("since") since: String? = null): CatalogResponse

    @GET("sync/version.php")
    suspend fun syncVersion(): SyncVersionResponse

    @POST("sync/transactions.php")
    suspend fun syncTransactions(@Body batch: SyncBatch): SyncResponse

    @GET("health.php")
    suspend fun health(): HealthResponse

    @GET("accounts/by_tag.php")
    suspend fun accountByTag(@Query("tag_uid") tagUid: String): AccountDto

    @GET("accounts/ledger.php")
    suspend fun tagLedger(
        @Query("tag_uid") tagUid: String,
        @Query("limit") limit: Int? = null,
    ): TagLedgerResponse

    @GET("accounts/open_tickets.php")
    suspend fun openTickets(): OpenTicketsResponse

    @POST("accounts/topup.php")
    suspend fun topUp(@Body req: TopUpRequest): TopUpResponse

    @POST("accounts/charge.php")
    suspend fun charge(@Body req: ChargeRequest): ChargeResponse

    @POST("accounts/void.php")
    suspend fun voidCharge(@Body req: VoidRequest): VoidResponse

    @POST("accounts/earn.php")
    suspend fun earn(@Body req: EarnRequest): EarnResponse

    @POST("accounts/redeem.php")
    suspend fun redeem(@Body req: RedeemRequest): RedeemResponse

    @POST("accounts/spend_points.php")
    suspend fun spendPoints(@Body req: SpendPointsRequest): SpendPointsResponse

    @GET("customers/index.php")
    suspend fun listCustomers(@Query("q") q: String? = null): CustomerListResponse

    @POST("customers/assign.php")
    suspend fun assignCustomer(@Body req: AssignRequest): AssignResponse

    @Multipart
    @POST("customers/enroll.php")
    suspend fun enrollCustomer(
        @Part("tag_uid") tagUid: RequestBody,
        @Part("name") name: RequestBody,
        @Part("email") email: RequestBody?,
        @Part("phone") phone: RequestBody?,
        @Part("contactable") contactable: RequestBody,
        @Part photo: MultipartBody.Part,
    ): EnrollResponse

    @POST("settings/update.php")
    suspend fun updateSettings(@Body req: SettingsUpdateRequest): SettingsUpdateResponse

    @POST("auth/logout.php")
    suspend fun logout(): Map<String, Any?>
}

/**
 * A 4xx/5xx the server explained in its JSON body — `error` is the machine code
 * ("already_enrolled", "photo_rejected", …). Anything else stays a plain IOException.
 */
class ApiException(
    val status: Int,
    val error: String?,
    val detail: String? = null,
) : Exception(error ?: "http_$status")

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
        // On a LAN POS a connect that takes >5 s is effectively down. A short connect timeout
        // bounds an outage poll to ~5 s (so the offline signal is snappy) and makes every failed
        // call surface faster; read/write stay 30 s for the larger catalog payloads.
        .connectTimeout(5, TimeUnit.SECONDS)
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

    /** Turn a Retrofit HTTP failure into an ApiException carrying the server's error code. */
    fun asApiException(t: Throwable): Throwable {
        if (t !is HttpException) return t
        val body = runCatching { t.response()?.errorBody()?.string() }.getOrNull()
        val parsed = body?.let { runCatching { moshi.adapter(ErrorResponse::class.java).fromJson(it) }.getOrNull() }
        return ApiException(t.code(), parsed?.error, parsed?.detail)
    }

    /**
     * Base URL for images. `image_url` / `photo_url` are stored relative to admin/,
     * so they resolve against the server root rather than the api/ path.
     *
     * The trailing "api/" is stripped case-insensitively — a keyboard that autocapitalises
     * the saved URL to ".../API/" must not leave a stray segment that 404s every image.
     */
    suspend fun imageBaseUrl(): String {
        val base = ensureTrailingSlash(session.baseUrl())
        val root = if (base.endsWith("api/", ignoreCase = true)) base.dropLast(4) else base
        return root + "admin/"
    }

    private fun ensureTrailingSlash(s: String): String =
        if (s.endsWith("/")) s else "$s/"
}
