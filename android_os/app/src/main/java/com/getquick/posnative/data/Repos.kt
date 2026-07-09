package com.getquick.posnative.data

import android.content.Context
import com.getquick.posnative.api.ApiClient
import com.getquick.posnative.api.LoginRequest
import com.getquick.posnative.api.SyncBatch
import com.getquick.posnative.api.TxDto
import com.getquick.posnative.api.TxItemDto
import com.getquick.posnative.db.CatalogDao
import com.getquick.posnative.db.CategoryEntity
import com.getquick.posnative.db.ItemEntity
import com.getquick.posnative.db.SaleDao
import com.getquick.posnative.db.SaleEntity
import com.getquick.posnative.db.SaleLineEntity
import com.getquick.posnative.db.TicketDao
import com.getquick.posnative.db.TicketEntity
import com.getquick.posnative.db.TicketLineEntity
import com.getquick.posnative.util.deviceId
import com.getquick.posnative.util.deviceLabel
import com.getquick.posnative.util.isoUtcNow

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
        dao.upsertItems(items)
        dao.upsertCategories(cats)
        dao.deleteItemsExcept(items.map { it.id })
        dao.deleteCategoriesExcept(cats.map { it.id })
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

/** Stored-value RFID cards: look up a keyfob's balance and add credit. */
class AccountRepo(
    private val client: ApiClient,
) {
    suspend fun lookup(keyfob: String) = runCatching {
        client.api().accountByKeyfob(keyfob)
    }

    /** Balance + holder + full activity statement (top-ups, charges with items). */
    suspend fun ledger(keyfob: String) = runCatching {
        client.api().cardLedger(keyfob)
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

    /** Debit a card for a sale. Idempotent by [transactionId]. */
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
