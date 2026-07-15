package com.getquick.posnative.data

import android.content.Context
import com.getquick.posnative.api.ApiClient
import com.getquick.posnative.api.EnrollResponse
import com.getquick.posnative.api.LoginRequest
import com.getquick.posnative.api.SyncBatch
import com.getquick.posnative.api.TxDto
import com.getquick.posnative.api.TxItemDto
import com.getquick.posnative.db.ActivityEntity
import com.getquick.posnative.db.CatalogDao
import com.getquick.posnative.db.CategoryEntity
import com.getquick.posnative.db.ItemEntity
import com.getquick.posnative.db.RewardEntity
import com.getquick.posnative.db.SaleDao
import com.getquick.posnative.db.SaleEntity
import com.getquick.posnative.db.SaleLineEntity
import com.getquick.posnative.db.TicketDao
import com.getquick.posnative.db.TicketEntity
import com.getquick.posnative.db.TicketLineEntity
import com.getquick.posnative.util.deviceId
import com.getquick.posnative.util.deviceLabel
import com.getquick.posnative.util.isoUtcNow
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

/** Login + sign-out. */
class AuthRepo(
    private val client: ApiClient,
    private val session: SessionStore,
    private val saleRepo: SaleRepo,
) {
    suspend fun login(ctx: Context, pin: String): Result<Unit> = runCatching {
        val resp = client.api().login(
            LoginRequest(
                pin = pin,
                device_id = deviceId(ctx),
                device_name = deviceLabel(ctx),
            )
        )
        session.saveSession(resp.token, resp.user.id, resp.user.name, resp.user.role)

        // Now that we hold a fresh token, flush any sales that queued while the
        // previous token was expired/offline. Best-effort: a sync failure here
        // must not turn a successful login into a failure.
        runCatching { saleRepo.syncAll() }
    }

    suspend fun logout(): Result<Unit> = runCatching {
        runCatching { client.api().logout() }
        session.clear()
        client.invalidate()
    }
}

/** Pulls catalog from /api/catalog and caches in Room. */
class CatalogRepo(
    private val dao: CatalogDao,
    private val client: ApiClient,
    private val session: SessionStore,
) {
    fun observeItems() = dao.observeActiveItems()
    fun observeItemsInCategory(catId: Int) = dao.observeItemsInCategory(catId)
    fun observeCategories() = dao.observeCategories()
    fun observeActivities() = dao.observeActivities()
    fun observeRewards() = dao.observeRewards()
    suspend fun item(id: Int) = dao.item(id)

    suspend fun refreshFromServer(): Result<Unit> = runCatching {
        val resp = client.api().catalog()

        // Persist server-side preferences (currency, business name, …)
        if (resp.settings.isNotEmpty()) {
            session.saveServerSettings(resp.settings)
        }

        val items = resp.items.map {
            ItemEntity(
                id = it.id,
                name = it.name,
                sku = it.sku,
                barcode = it.barcode,
                priceCents = it.price_cents,
                categoryId = it.category_id,
                imageUrl = it.image_url,
                quickAdd = it.quick_add == 1,
                sortOrder = it.sort_order,
                active = it.active == 1,
            )
        }
        val cats = resp.categories.map {
            CategoryEntity(
                id = it.id, name = it.name,
                sortOrder = it.sort_order, active = it.active == 1,
            )
        }
        val activities = resp.activities.map {
            ActivityEntity(
                id = it.id, name = it.name, pointsValue = it.points_value,
                sortOrder = it.sort_order, active = it.active == 1,
            )
        }
        val rewards = resp.rewards.map {
            RewardEntity(
                id = it.id, name = it.name, pointsCost = it.points_cost,
                sortOrder = it.sort_order, active = it.active == 1,
            )
        }
        dao.upsertItems(items)
        dao.upsertCategories(cats)
        dao.upsertActivities(activities)
        dao.upsertRewards(rewards)
        dao.deleteItemsExcept(items.map { it.id })
        dao.deleteCategoriesExcept(cats.map { it.id })
        dao.deleteActivitiesExcept(activities.map { it.id })
        dao.deleteRewardsExcept(rewards.map { it.id })
    }
}

/** Records sales locally then attempts sync. */
class SaleRepo(
    private val dao: SaleDao,
    private val client: ApiClient,
    private val session: SessionStore,
) {
    suspend fun completeSale(sale: SaleEntity, lines: List<SaleLineEntity>): Result<Boolean> =
        runCatching {
            dao.insertSale(sale)
            dao.insertLines(lines)
            runCatching { syncAll() }.getOrDefault(false)
        }

    suspend fun syncAll(): Boolean {
        val pending = dao.unsynced()
        if (pending.isEmpty()) return false

        val batch = pending.map { s ->
            val ls = dao.linesFor(s.id)
            TxDto(
                id = s.id,
                device_id = s.deviceId,
                user_id = s.userId,
                status = s.status,
                payment_type = s.paymentType,
                subtotal_cents = s.subtotalCents,
                discount_cents = s.discountCents,
                tax_cents = s.taxCents,
                tip_cents = s.tipCents,
                total_cents = s.totalCents,
                cash_received_cents = s.cashReceivedCents,
                cash_change_cents = s.cashChangeCents,
                client_created_at = s.clientCreatedAt,
                notes = s.notes,
                items = ls.map { l ->
                    TxItemDto(
                        id = l.id,
                        item_id = l.itemId,
                        name_snapshot = l.nameSnapshot,
                        qty = l.qty,
                        unit_price_cents = l.unitPriceCents,
                        line_total_cents = l.lineTotalCents,
                    )
                },
            )
        }

        val resp = client.api().syncTransactions(SyncBatch(batch))
        val accepted = resp.accepted.toSet()
        var acceptedCount = 0
        for (s in pending) {
            val update = if (s.id in accepted) {
                acceptedCount++
                s.copy(synced = true, syncAttempts = s.syncAttempts + 1)
            } else {
                s.copy(syncAttempts = s.syncAttempts + 1)
            }
            dao.updateSale(update)
        }
        return acceptedCount > 0
    }

    fun observeUnsyncedCount() = dao.observeUnsyncedCount()

    // ---- History ----
    fun observeRecent(limit: Int = 200) = dao.observeRecent(limit)
    fun observeSince(sinceIso: String) = dao.observeSince(sinceIso)
    fun observeTotalsSince(sinceIso: String) = dao.observeTotalsSince(sinceIso)
    suspend fun sale(id: String) = dao.sale(id)
    suspend fun linesFor(saleId: String) = dao.linesFor(saleId)
}

/** Stored-value RFID wristbands: look up a keyfob's balance and add credit. */
class AccountRepo(
    private val client: ApiClient,
    private val session: SessionStore,
) {
    suspend fun lookup(keyfob: String) = runCatching {
        client.api().accountByKeyfob(keyfob)
    }

    /** Balance + holder + activity statement. [limit] slices the entries (total_entries has the count). */
    suspend fun ledger(keyfob: String, limit: Int? = null) = runCatching {
        client.api().wristbandLedger(keyfob, limit)
    }

    suspend fun topUp(
        keyfob: String,
        amountCents: Int,
        holderName: String? = null,
        note: String? = null,
    ) = runCatching {
        client.api().topUp(
            com.getquick.posnative.api.TopUpRequest(
                keyfob = keyfob,
                amount_cents = amountCents,
                holder_name = holderName?.ifBlank { null },
                note = note?.ifBlank { null },
            )
        )
    }

    /** Debit a wristband for a sale. Idempotent by [transactionId]. */
    suspend fun charge(
        keyfob: String,
        amountCents: Int,
        transactionId: String,
        note: String? = null,
    ) = runCatching {
        client.api().charge(
            com.getquick.posnative.api.ChargeRequest(
                keyfob = keyfob,
                amount_cents = amountCents,
                transaction_id = transactionId,
                note = note?.ifBlank { null },
            )
        )
    }

    /** Award an activity's loyalty points to a wristband (staff-initiated). */
    suspend fun earn(keyfob: String, activityId: Int, note: String? = null) = runCatching {
        client.api().earn(
            com.getquick.posnative.api.EarnRequest(
                keyfob = keyfob,
                activity_id = activityId,
                note = note?.ifBlank { null },
            )
        )
    }

    /** Redeem a reward against a wristband's points. */
    suspend fun redeem(keyfob: String, rewardId: Int, note: String? = null) = runCatching {
        client.api().redeem(
            com.getquick.posnative.api.RedeemRequest(
                keyfob = keyfob,
                reward_id = rewardId,
                note = note?.ifBlank { null },
            )
        )
    }

    /** Spend points like money toward a sale. Idempotent by [transactionId]. */
    suspend fun spendPoints(keyfob: String, points: Int, transactionId: String, note: String? = null) = runCatching {
        client.api().spendPoints(
            com.getquick.posnative.api.SpendPointsRequest(
                keyfob = keyfob,
                points = points,
                transaction_id = transactionId,
                note = note?.ifBlank { null },
            )
        )
    }

    /** Existing customers for the "Assign to Customer" picker (optionally filtered by [q]). */
    suspend fun listCustomers(q: String? = null) = runCatching {
        client.api().listCustomers(q?.ifBlank { null }).customers
    }

    /** Link an EXISTING customer to a tapped wristband. One band per customer. */
    suspend fun assignCustomer(keyfob: String, customerId: Int) = runCatching {
        client.api().assignCustomer(
            com.getquick.posnative.api.AssignRequest(keyfob = keyfob, customer_id = customerId)
        )
    }

    /**
     * Create a customer profile and bind it to [keyfob]. Online only — a face photo
     * is too big to queue, and enrollment is never time-critical the way a sale is.
     * Failures surface as [ApiException] so the caller can react to "already_enrolled".
     */
    suspend fun enroll(
        keyfob: String,
        name: String,
        email: String? = null,
        phone: String? = null,
        contactable: Boolean = true,
        photo: File,
    ): Result<EnrollResponse> = try {
        val text = "text/plain".toMediaType()
        Result.success(
            client.api().enrollCustomer(
                keyfob = keyfob.toRequestBody(text),
                name   = name.toRequestBody(text),
                email  = email?.ifBlank { null }?.toRequestBody(text),
                phone  = phone?.ifBlank { null }?.toRequestBody(text),
                contactable = (if (contactable) "1" else "0").toRequestBody(text),
                photo  = MultipartBody.Part.createFormData(
                    "photo", photo.name, photo.asRequestBody("image/jpeg".toMediaType()),
                ),
            )
        )
    } catch (t: Throwable) {
        Result.failure(client.asApiException(t))
    }

    /** Manager/admin: void a band charge (by its ledger id), crediting the amount back. */
    suspend fun voidCharge(keyfob: String, ledgerId: Int, reason: String? = null) = runCatching {
        client.api().voidCharge(
            com.getquick.posnative.api.VoidRequest(
                keyfob = keyfob, ledger_id = ledgerId, reason = reason?.ifBlank { null },
            )
        )
    }

    /** Manager/admin: change the top-up denomination set. Returns the normalized cents list. */
    suspend fun updateDenominations(cents: List<Int>): Result<List<Int>> = try {
        val resp = client.api().updateSettings(
            com.getquick.posnative.api.SettingsUpdateRequest(topup_denominations_cents = cents)
        )
        session.setDenominations(resp.topup_denominations_cents)
        Result.success(resp.topup_denominations_cents)
    } catch (t: Throwable) {
        Result.failure(client.asApiException(t))
    }

    /** Absolute URL for a stored `photo_url` / `image_url`, or null. */
    suspend fun imageUrl(relative: String?): String? = when {
        relative.isNullOrEmpty()       -> null
        relative.startsWith("http")    -> relative
        else                           -> client.imageBaseUrl() + relative
    }
}

/** Local-only ticket store (parked carts). Server sync of tickets is a future phase. */
class TicketRepo(
    private val dao: TicketDao,
    private val session: SessionStore,
) {
    fun observeOpen() = dao.observeOpen()
    fun observeOpenCount() = dao.observeOpenCount()

    suspend fun ticket(id: String) = dao.ticket(id)
    suspend fun lines(id: String) = dao.lines(id)

    /** Save (or overwrite) the cart as a ticket. */
    suspend fun saveTicket(ticket: TicketEntity, lines: List<TicketLineEntity>) {
        dao.upsertTicket(ticket)
        dao.clearLines(ticket.id)
        if (lines.isNotEmpty()) dao.upsertLines(lines)
    }

    suspend fun close(id: String) = dao.setStatus(id, "closed", isoUtcNow())
    suspend fun void(id: String)  = dao.setStatus(id, "voided", isoUtcNow())
    suspend fun delete(id: String) = dao.delete(id)
}
