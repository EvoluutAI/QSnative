package com.getquick.posnative.ui.park

import android.content.Context
import java.io.IOException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.getquick.posnative.ServiceLocator
import com.getquick.posnative.api.ApiException
import com.getquick.posnative.db.SaleEntity
import com.getquick.posnative.db.SaleLineEntity
import com.getquick.posnative.ui.pos.CartBridge
import com.getquick.posnative.ui.pos.CartLine
import com.getquick.posnative.util.deviceId
import com.getquick.posnative.util.isoUtcNow
import com.getquick.posnative.util.newUuid
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Process-scoped signal: a park just succeeded (the cart was charged to a tag's open ticket).
 * PosVm observes this and clears the now-charged cart from the POS screen. Parking does NOT
 * clear the POS cart up front, so cancelling a park leaves the cart intact.
 */
object ParkResultBridge {
    val parked = MutableStateFlow(false)
    fun signalParked() { parked.value = true }
    fun consume() { parked.value = false }
}

data class ParkUi(
    val cart: List<CartLine> = emptyList(),
    val scannedTagUid: String? = null,
    val processing: Boolean = false,       // tag lookup or charge in flight
    val error: String? = null,
    // ---- block outcomes (park refused) ----
    val overCap: Boolean = false,          // already at/over the cap, or this cart would exceed it
    val needsAssignment: Boolean = false,  // tapped tag has no customer profile
    val tabLimitCents: Int = 0,
    val outstandingCents: Int = 0,
    // ---- coins ----
    val choosingCoins: Boolean = false,    // tag read; waiting for staff to settle the coin split
    val coinsEnabled: Boolean = false,     // coin payments are switched on (synced from settings)
    val coinsPartialEnabled: Boolean = false,  // off = coins must cover the whole ticket
    val centsPerPoint: Int = 1,
    val pointsBalance: Int = 0,            // coins on the tapped tag
    val coinsApplied: Int = 0,             // coins staff chose to put toward this ticket
    val pointsAfter: Int? = null,          // coins left once they were taken
    // ---- success ----
    val done: Boolean = false,
    val customerName: String? = null,
    val chargedCents: Int = 0,             // what went onto the open ticket — the total, less coins
    val newBalanceCents: Int = 0,          // resulting tag balance (negative = the open ticket)
) {
    val totalCents get() = cart.sumOf { it.lineTotalCents }
    val blocked get() = overCap || needsAssignment

    /** Coins needed to cover the whole ticket. Rounded UP so they never leave a stray cent owed. */
    val coinsForFullSale get() = if (totalCents <= 0) 0 else (totalCents + centsPerPoint - 1) / centsPerPoint

    /** Most coins this ticket can take from this customer — never more than it needs or they hold. */
    val maxCoins get() = minOf(pointsBalance, coinsForFullSale)

    /** The customer holds enough coins to pay for the whole ticket. */
    val coinsCoverSale get() = pointsBalance >= coinsForFullSale

    /** Ask about coins only when they're switched on and the customer actually holds some. */
    val coinsOffered get() = coinsEnabled && pointsBalance > 0 && totalCents > 0

    val coinsValueCents get() = coinsApplied * centsPerPoint

    /** What's left for the open ticket once the coins are counted. */
    val remainderCents get() = (totalCents - coinsValueCents).coerceAtLeast(0)
}

/**
 * "Park Ticket": tap the customer's tag, check their open ticket against the cap, and — if there's
 * room — charge the itemized cart to the tag. That charge grows their open ticket (the same tab the
 * Open Tickets list / badge / admin read), so a parked ticket is just a server-side open ticket with
 * full line-item detail. All-or-nothing on the cap: if the cart would push them over, nothing moves.
 * When the customer holds coins, staff settle the coin split first and only the remainder is parked.
 */
class ParkVm(
    private val ctx: Context,
    private val sl: ServiceLocator,
) : ViewModel() {

    private val _ui = MutableStateFlow(ParkUi(cart = CartBridge.peek()))
    val ui = _ui.asStateFlow()

    /** Stable per (cart, tag) so a re-tap after a lost response can't double-charge the same tag. */
    private var pendingSaleId: String? = null
    private var pendingSaleTag: String? = null

    /** Coins already taken against [pendingSaleId]. Nothing hands them back, so a retry after a
     *  failed money leg has to offer the same count again instead of parking the full total. */
    private var committedCoins = 0

    /** The tag's money balance as read at lookup — what it still is when coins cover the lot. */
    private var balanceCents = 0

    /** The customer tapped their tag. Check eligibility, then park (charge) if under the cap. */
    fun onTagScanned(tagUid: String) {
        if (tagUid.isBlank()) return
        val s = _ui.value
        if (s.processing || s.done) return
        if (tagUid == s.scannedTagUid && (s.blocked || s.choosingCoins)) return   // tap already settled
        _ui.update {
            it.copy(scannedTagUid = tagUid, processing = true, error = null,
                overCap = false, needsAssignment = false, choosingCoins = false, coinsApplied = 0)
        }
        viewModelScope.launch {
            val cap = sl.session.tabLimitCents()
            val coinsOn = sl.session.pointsTenderEnabled()
            val partialOn = sl.session.pointsPartialEnabled()
            val rate = sl.session.centsPerPoint()
            val lookup = sl.accountRepo.lookup(tagUid)
            val acct = lookup.getOrNull()
            if (acct == null) {
                // A connection failure is already shown by the app-wide offline banner — don't
                // surface the raw "Failed to connect to <ip>:<port>" string.
                val t = lookup.exceptionOrNull()
                val msg = if (t is IOException) null else "Couldn't read the tag. Please try again."
                _ui.update { it.copy(processing = false, error = msg) }
                return@launch
            }
            val customer = acct.customer
            if (customer == null) {
                // No profile → no name/UID and can't hold a named open ticket.
                _ui.update { it.copy(processing = false, needsAssignment = true) }
                return@launch
            }
            balanceCents = acct.balance_cents
            val outstanding = acct.outstanding_cents
            _ui.update {
                it.copy(tabLimitCents = cap, outstandingCents = outstanding, customerName = customer.name,
                    coinsEnabled = coinsOn, coinsPartialEnabled = partialOn, centsPerPoint = rate,
                    pointsBalance = acct.points_balance)
            }
            // How many coins to put in is staff's call, so stop and ask before anything is charged.
            if (_ui.value.coinsOffered) {
                _ui.update { it.copy(processing = false, choosingCoins = true) }
                return@launch
            }
            payAndPark(tagUid, customer.name, cap)
        }
    }

    /** Put coins toward the ticket, capped at what it needs and what the customer holds. */
    fun setCoins(coins: Int) = _ui.update { it.copy(coinsApplied = coins.coerceIn(0, it.maxCoins), error = null) }

    fun useAllCoins() = _ui.update { it.copy(coinsApplied = it.maxCoins, error = null) }

    fun clearCoins() = _ui.update { it.copy(coinsApplied = 0, error = null) }

    /** Staff settled the coin split — take the coins, then park whatever they didn't cover. */
    fun confirmPark() {
        val s = _ui.value
        val tagUid = s.scannedTagUid ?: return
        val customerName = s.customerName ?: return
        if (s.processing || s.done) return
        _ui.update { it.copy(processing = true, error = null, choosingCoins = false) }
        viewModelScope.launch { payAndPark(tagUid, customerName, s.tabLimitCents) }
    }

    private suspend fun payAndPark(tagUid: String, customerName: String, cap: Int) {
        val state = _ui.value
        val cart = state.cart
        if (cart.isEmpty()) {
            _ui.update { it.copy(processing = false, error = "Cart is empty.") }
            return
        }
        val total = cart.sumOf { it.lineTotalCents }
        // Fresh id for a new tag; reuse it for a retry on the SAME tag (both endpoints are
        // idempotent by it, so a replay neither re-spends coins nor re-charges the tag).
        if (pendingSaleTag != tagUid) {
            pendingSaleId = newUuid(); pendingSaleTag = tagUid; committedCoins = 0
        }
        val saleId = pendingSaleId!!
        // A retry after a half-finished park owes the coins already taken, not the panel's count.
        val coins = committedCoins.takeIf { it > 0 } ?: state.coinsApplied

        // The cap only governs what actually lands on the open ticket, and coins never touch the
        // balance. Check it before spending any, or a refused park would strand them.
        val plannedRemainder = (total - coins * state.centsPerPoint).coerceAtLeast(0)
        if (cap > 0 && state.outstandingCents >= cap && plannedRemainder > 0) {
            _ui.update { it.copy(processing = false, overCap = true) }
            return
        }

        var coinsValueCents = 0
        if (coins > 0) {
            val res = sl.accountRepo.spendPoints(tagUid, coins, saleId, total)
            val spend = res.getOrNull()
            if (res.isFailure) {
                val msg = when ((res.exceptionOrNull() as? ApiException)?.error) {
                    "points_not_spendable" -> "Coin payments are switched off. Park this on the tag instead."
                    else -> "Couldn't take the coins — nothing was charged. Try again."
                }
                _ui.update { it.copy(processing = false, error = msg) }
                return
            }
            if (spend == null || !spend.ok) {
                val msg = when (spend?.error) {
                    "insufficient_points" -> "Not enough coins for this ticket."
                    "partial_not_allowed" -> "Coins have to cover the whole ticket — this one takes " +
                        "${spend.points_required ?: state.coinsForFullSale}."
                    "points_exceed_total" -> "That's more coins than this ticket needs."
                    "tag_not_found"       -> "That tag has no customer profile."
                    "tag_inactive"        -> "That tag is inactive."
                    else                  -> "Coin payment declined."
                }
                // points_exceed_total is the one decline that carries no balance, and its default
                // zero would wrongly show the customer as having no coins left.
                val left = if (spend != null && spend.error != "points_exceed_total") spend.points_balance else null
                _ui.update { it.copy(processing = false, pointsBalance = left ?: it.pointsBalance, error = msg) }
                return
            }
            // Spent now, and unspendable. Hold the count for a retry and show what was taken.
            committedCoins = spend.points_spent
            coinsValueCents = spend.value_cents
            _ui.update { it.copy(coinsApplied = spend.points_spent, pointsAfter = spend.points_balance) }
        }

        // The rate the server applied wins over the local one; a zero remainder skips the charge
        // outright, both because there is nothing to park and because charge refuses an empty amount.
        val remainder = (total - coinsValueCents).coerceAtLeast(0)
        var balanceAfter = balanceCents
        if (remainder > 0) {
            val res = sl.accountRepo.charge(tagUid, remainder, saleId, note = "Open ticket $tagUid")
            if (res.isFailure) {
                _ui.update { it.copy(processing = false,
                    error = "Couldn't park: ${res.exceptionOrNull()?.message}. Try again.") }
                return
            }
            val ok = res.getOrNull()
            if (ok == null || !ok.ok) {
                when (ok?.error) {
                    // All-or-nothing: this cart would push them over the cap → refuse the whole park.
                    // Once coins are in, though, saying "nothing was charged" would be a lie.
                    "tab_limit_reached" -> if (coins > 0) _ui.update { it.copy(processing = false,
                            error = "The coins went through, but the rest is over the open-ticket cap. " +
                                "Take a payment (Add Credit), then tap the tag again.") }
                        else _ui.update { it.copy(processing = false, overCap = true) }
                    "tag_inactive"      -> _ui.update { it.copy(processing = false, error = "That tag is inactive.") }
                    "tag_not_found"     -> _ui.update { it.copy(processing = false, needsAssignment = true) }
                    else                -> _ui.update { it.copy(processing = false, error = "Park declined.") }
                }
                return
            }
            balanceAfter = ok.balance_cents
        }

        // Record the itemized sale so the open ticket carries full line-item detail, then sync.
        val sale = SaleEntity(
            id = saleId,
            deviceId = deviceId(ctx),
            userId = sl.session.userId(),
            status = "paid",
            paymentType = when {
                coins <= 0               -> "rfid"
                coinsValueCents >= total -> "points"
                else                     -> "split"
            },
            subtotalCents = total,
            // Never reduced by the coin portion — every revenue report sums this column.
            totalCents = total,
            pointsSpent      = coins.takeIf { it > 0 },
            pointsValueCents = coinsValueCents.takeIf { coins > 0 },
            clientCreatedAt = isoUtcNow(),
            cashierName = sl.session.userName().ifBlank { null },
            notes = "Open ticket $tagUid",
            tabOwedAfterCents = if (remainder > 0 && balanceAfter < 0) -balanceAfter else null,
        )
        val lines = cart.map { l ->
            SaleLineEntity(
                id = newUuid(), saleId = saleId, itemId = l.itemId,
                nameSnapshot = l.name, qty = l.qty,
                unitPriceCents = l.unitPriceCents, lineTotalCents = l.lineTotalCents,
            )
        }
        sl.saleRepo.completeSale(sale, lines)

        CartBridge.take()
        ParkResultBridge.signalParked()   // tell POS to clear the now-charged cart
        _ui.update {
            it.copy(processing = false, done = true, customerName = customerName,
                chargedCents = remainder, newBalanceCents = balanceAfter)
        }
    }

    /** After a block/error: clear the tapped tag so staff can tap another (keeps the cart). */
    fun reset() = _ui.update { ParkUi(cart = it.cart) }

    class Factory(private val ctx: Context, private val sl: ServiceLocator) :
        ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ParkVm(ctx.applicationContext, sl) as T
    }
}
