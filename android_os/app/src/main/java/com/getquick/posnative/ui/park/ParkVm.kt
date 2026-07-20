package com.getquick.posnative.ui.park

import android.content.Context
import java.io.IOException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.getquick.posnative.ServiceLocator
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
    // ---- success ----
    val done: Boolean = false,
    val customerName: String? = null,
    val chargedCents: Int = 0,             // this order's amount, added to the open ticket
    val newBalanceCents: Int = 0,          // resulting tag balance (negative = the open ticket)
) {
    val totalCents get() = cart.sumOf { it.lineTotalCents }
    val blocked get() = overCap || needsAssignment
}

/**
 * "Park Ticket": tap the customer's tag, check their open ticket against the cap, and — if there's
 * room — charge the itemized cart to the tag. That charge grows their open ticket (the same tab the
 * Open Tickets list / badge / admin read), so a parked ticket is just a server-side open ticket with
 * full line-item detail. All-or-nothing on the cap: if the cart would push them over, nothing moves.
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

    /** The customer tapped their tag. Check eligibility, then park (charge) if under the cap. */
    fun onTagScanned(tagUid: String) {
        if (tagUid.isBlank()) return
        val s = _ui.value
        if (s.processing || s.done) return
        if (tagUid == s.scannedTagUid && s.blocked) return   // don't re-run an already-blocked tap
        _ui.update {
            it.copy(scannedTagUid = tagUid, processing = true, error = null,
                overCap = false, needsAssignment = false)
        }
        viewModelScope.launch {
            val cap = sl.session.tabLimitCents()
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
            val outstanding = acct.outstanding_cents
            _ui.update {
                it.copy(tabLimitCents = cap, outstandingCents = outstanding, customerName = customer.name)
            }
            // Already at/over the cap (tabs enabled) → no room, refuse before charging.
            if (cap > 0 && outstanding >= cap) {
                _ui.update { it.copy(processing = false, overCap = true) }
                return@launch
            }
            chargeToOpenTicket(tagUid, customer.name, cap)
        }
    }

    private suspend fun chargeToOpenTicket(tagUid: String, customerName: String, cap: Int) {
        val cart = _ui.value.cart
        if (cart.isEmpty()) {
            _ui.update { it.copy(processing = false, error = "Cart is empty.") }
            return
        }
        val total = cart.sumOf { it.lineTotalCents }
        // Fresh id for a new tag; reuse it for a retry on the SAME tag (charge.php is idempotent by it).
        if (pendingSaleTag != tagUid) { pendingSaleId = newUuid(); pendingSaleTag = tagUid }
        val saleId = pendingSaleId!!

        val res = sl.accountRepo.charge(tagUid, total, saleId, note = "Open ticket $tagUid")
        if (res.isFailure) {
            _ui.update { it.copy(processing = false,
                error = "Couldn't park: ${res.exceptionOrNull()?.message}. Try again.") }
            return
        }
        val ok = res.getOrNull()
        if (ok == null || !ok.ok) {
            when (ok?.error) {
                // All-or-nothing: this cart would push them over the cap → refuse the whole park.
                "tab_limit_reached" -> _ui.update { it.copy(processing = false, overCap = true) }
                "tag_inactive"      -> _ui.update { it.copy(processing = false, error = "That tag is inactive.") }
                "tag_not_found"     -> _ui.update { it.copy(processing = false, needsAssignment = true) }
                else                -> _ui.update { it.copy(processing = false, error = "Park declined.") }
            }
            return
        }
        val balanceAfter = ok.balance_cents

        // Record the itemized sale so the open ticket carries full line-item detail, then sync.
        val sale = SaleEntity(
            id = saleId,
            deviceId = deviceId(ctx),
            userId = sl.session.userId(),
            status = "paid",
            paymentType = "rfid",
            subtotalCents = total,
            totalCents = total,
            clientCreatedAt = isoUtcNow(),
            cashierName = sl.session.userName().ifBlank { null },
            notes = "Open ticket $tagUid",
            tabOwedAfterCents = if (balanceAfter < 0) -balanceAfter else null,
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
                chargedCents = total, newBalanceCents = balanceAfter)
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
