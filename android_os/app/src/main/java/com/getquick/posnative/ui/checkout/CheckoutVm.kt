package com.getquick.posnative.ui.checkout

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.getquick.posnative.ServiceLocator
import com.getquick.posnative.db.SaleEntity
import com.getquick.posnative.db.SaleLineEntity
import com.getquick.posnative.ui.pos.CartBridge
import com.getquick.posnative.ui.pos.CartLine
import com.getquick.posnative.util.deviceId
import com.getquick.posnative.util.dollarsToCents
import com.getquick.posnative.util.formatMoney
import com.getquick.posnative.util.isoUtcNow
import com.getquick.posnative.util.newUuid
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PayMethod { CASH, TAP_TO_PAY }   // TAP_TO_PAY = RFID stored-value band

data class CheckoutUi(
    val cart: List<CartLine> = emptyList(),
    val method: PayMethod = PayMethod.TAP_TO_PAY,   // tap-only software
    val tendered: String = "",
    val processing: Boolean = false,
    val completed: Boolean = false,
    val error: String? = null,
    val didSync: Boolean = false,
    val saleId: String? = null,
    /** Keyfob id read from an RFID/NFC tap (null until a wristband is scanned). */
    val scannedKeyfob: String? = null,
    val keyfobBalanceCents: Int? = null,     // null = not looked up yet
    val keyfobFound: Boolean = false,
    val lookingBalance: Boolean = false,
    val wristbandBalanceAfterCents: Int? = null,  // remaining balance after a successful charge
    /** Stable across retries so an RFID charge can't double-debit. */
    val pendingSaleId: String? = null,
    // Loyalty points applied as a tender (RFID band checkout only).
    val pointsBalance: Int = 0,              // points on the tapped wristband
    val centsPerPoint: Int = 1,              // what a point is worth at checkout
    val pointsToApply: Int = 0,              // points the customer chose to spend
    val pointsAppliedCents: Int = 0,         // cash value of points spent (set on success)
    val pointsBalanceAfter: Int? = null,     // points remaining after the sale
) {
    val subtotalCents  get() = cart.sumOf { it.lineTotalCents }
    val totalCents     get() = subtotalCents
    val tenderedCents  get() = dollarsToCents(tendered)
    val changeCents    get() = (tenderedCents - totalCents).coerceAtLeast(0)
    val sufficientCash get() = method != PayMethod.CASH || tenderedCents >= totalCents
    /** For RFID: a wristband is scanned and its balance is known. A short balance runs a tab
     *  (server-capped), so we no longer require it to cover the total. */
    val rfidReady get() = scannedKeyfob != null && keyfobBalanceCents != null

    /** Cash value of the points the customer chose to apply. */
    val pointsDiscountCents get() = pointsToApply * centsPerPoint
    /** What's left to charge the band after points are applied. */
    val remainderCents get() = (totalCents - pointsDiscountCents).coerceAtLeast(0)
    /** Most points that can usefully go toward this sale (bounded by balance and total). */
    val maxApplicablePoints get() =
        if (centsPerPoint > 0) minOf(pointsBalance, totalCents / centsPerPoint) else 0

    /** True when the remaining charge will push the band into a tab (outstanding). */
    val willRunTab get() = keyfobBalanceCents != null && keyfobBalanceCents < remainderCents
}

class CheckoutVm(
    private val ctx: Context,
    private val sl: ServiceLocator,
) : ViewModel() {

    private val _ui = MutableStateFlow(CheckoutUi(cart = CartBridge.peek()))
    val ui = _ui.asStateFlow()

    init {
        // The point-value rate comes from the synced catalog settings.
        viewModelScope.launch {
            _ui.update { it.copy(centsPerPoint = sl.session.centsPerPoint()) }
        }
    }

    /** An RFID/NFC wristband was tapped. Capture its keyfob id and pull its balance + points. */
    fun onKeyfobScanned(keyfob: String) {
        if (keyfob.isBlank()) return
        if (keyfob == _ui.value.scannedKeyfob) return
        _ui.update {
            it.copy(scannedKeyfob = keyfob, error = null, lookingBalance = true,
                keyfobBalanceCents = null, keyfobFound = false, pointsBalance = 0, pointsToApply = 0)
        }
        viewModelScope.launch {
            sl.accountRepo.lookup(keyfob)
                .onSuccess { acct ->
                    _ui.update {
                        it.copy(lookingBalance = false, keyfobFound = acct.found,
                            keyfobBalanceCents = acct.balance_cents, pointsBalance = acct.points_balance)
                    }
                }
                .onFailure { t ->
                    _ui.update { it.copy(lookingBalance = false, error = "Couldn't read wristband: ${t.message}") }
                }
        }
    }

    /** Choose how many points to apply to this sale (clamped to what's usable). */
    fun setPointsToApply(points: Int) = _ui.update {
        it.copy(pointsToApply = points.coerceIn(0, it.maxApplicablePoints), error = null)
    }

    /** Apply the maximum usable points, or clear them if already maxed. */
    fun toggleMaxPoints() = _ui.update {
        val max = it.maxApplicablePoints
        it.copy(pointsToApply = if (it.pointsToApply >= max) 0 else max, error = null)
    }

    /** Clear the scanned wristband to tap a different one. */
    fun clearKeyfob() = _ui.update {
        it.copy(scannedKeyfob = null, keyfobBalanceCents = null, keyfobFound = false,
            lookingBalance = false, error = null, pointsBalance = 0, pointsToApply = 0)
    }

    fun complete() {
        val state = _ui.value
        if (state.cart.isEmpty()) return
        if (state.method == PayMethod.TAP_TO_PAY) {
            if (state.scannedKeyfob == null) {
                _ui.update { it.copy(error = "Tap an RFID wristband to continue.") }
                return
            }
            if (state.lookingBalance) {
                _ui.update { it.copy(error = "Reading wristband balance…") }
                return
            }
            if (!state.rfidReady) {
                _ui.update { it.copy(error = "Wristband balance is too low for this sale.") }
                return
            }
        }
        if (state.method == PayMethod.CASH && !state.sufficientCash) {
            _ui.update { it.copy(error = "Cash tendered is less than the total.") }
            return
        }

        viewModelScope.launch {
            // Reuse a stable id across retries so an RFID charge is never double-applied.
            val saleId = state.pendingSaleId ?: newUuid()
            _ui.update { it.copy(processing = true, error = null, pendingSaleId = saleId) }

            val cents  = state.totalCents
            var payType = when (state.method) {
                PayMethod.CASH -> "cash"
                PayMethod.TAP_TO_PAY -> "rfid"
            }
            val userId = sl.session.userId()
            val userName = sl.session.userName().ifBlank { null }

            // For RFID: apply points (a tender), then debit the wristband for the remainder —
            // authoritative, online. Both steps key off saleId, so a retry replays as a no-op.
            var balanceAfter: Int? = null
            var pointsValueCents = 0
            var pointsRemaining: Int? = null
            if (state.method == PayMethod.TAP_TO_PAY) {
                val keyfob = state.scannedKeyfob!!
                val applyPts = state.pointsToApply.coerceIn(0, state.maxApplicablePoints)

                // 1) Spend points first (idempotent by saleId).
                if (applyPts > 0) {
                    val sRes = sl.accountRepo.spendPoints(keyfob, applyPts, saleId, note = "Points on sale")
                    val sOk = sRes.getOrNull()
                    if (sRes.isFailure) {
                        _ui.update { it.copy(processing = false,
                            error = "Points couldn't be applied: ${sRes.exceptionOrNull()?.message}. Try again.") }
                        return@launch
                    }
                    if (sOk == null || !sOk.ok) {
                        val msg = when (sOk?.error) {
                            "insufficient_points" -> "Not enough points on this wristband."
                            "wristband_not_found" -> "That wristband has no points."
                            else                  -> "Points couldn't be applied."
                        }
                        _ui.update { it.copy(processing = false, error = msg) }
                        return@launch
                    }
                    pointsValueCents = sOk.value_cents
                    pointsRemaining  = sOk.points_balance
                    payType = "split"
                }

                // 2) Charge the band for whatever the points didn't cover.
                val remainder = (cents - pointsValueCents).coerceAtLeast(0)
                if (remainder > 0) {
                    val res = sl.accountRepo.charge(keyfob, remainder, saleId, note = "RFID $keyfob")
                    val chargeOk = res.getOrNull()
                    if (res.isFailure) {
                        _ui.update { it.copy(processing = false,
                            error = "Wristband charge failed: ${res.exceptionOrNull()?.message}. Try again.") }
                        return@launch
                    }
                    if (chargeOk == null || !chargeOk.ok) {
                        val bal = chargeOk?.balance_cents
                        val msg = when (chargeOk?.error) {
                            "tab_limit_reached"  -> "Over the tab limit — settle up before charging more."
                            "insufficient_funds" -> "Insufficient balance — wristband has ${bal?.formatMoney() ?: "no funds"}."
                            "wristband_not_found"     -> "That wristband has no balance. Top it up first."
                            "wristband_inactive"      -> "That wristband is inactive."
                            else                  -> "Wristband charge declined."
                        }
                        _ui.update { it.copy(processing = false,
                            keyfobBalanceCents = bal ?: it.keyfobBalanceCents, error = msg) }
                        return@launch
                    }
                    balanceAfter = chargeOk.balance_cents
                } else {
                    // Points covered the whole sale — no money charged.
                    balanceAfter = state.keyfobBalanceCents
                }
            }

            val sale = SaleEntity(
                id = saleId,
                deviceId = deviceId(ctx),
                userId = userId,
                status = "paid",
                paymentType = payType,
                subtotalCents = cents,
                totalCents = cents,
                cashReceivedCents = if (state.method == PayMethod.CASH) state.tenderedCents else null,
                cashChangeCents   = if (state.method == PayMethod.CASH) state.changeCents else null,
                clientCreatedAt = isoUtcNow(),
                cashierName = userName,
                notes = if (state.method == PayMethod.TAP_TO_PAY) "RFID ${state.scannedKeyfob}" else null,
            )
            val lines = state.cart.map { l ->
                SaleLineEntity(
                    id = newUuid(),
                    saleId = saleId,
                    itemId = l.itemId,
                    nameSnapshot = l.name,
                    qty = l.qty,
                    unitPriceCents = l.unitPriceCents,
                    lineTotalCents = l.lineTotalCents,
                )
            }

            // If this sale was made from a parked ticket, close the ticket on success.
            val closingTicketId = CartBridge.peekTicketId()

            sl.saleRepo.completeSale(sale, lines)
                .onSuccess { didSync ->
                    if (closingTicketId != null) {
                        runCatching { sl.ticketRepo.close(closingTicketId) }
                    }
                    CartBridge.take()  // clears lines + ticketId
                    _ui.update {
                        it.copy(
                            processing = false,
                            completed = true,
                            didSync = didSync,
                            saleId = saleId,
                            wristbandBalanceAfterCents = balanceAfter,
                            pointsAppliedCents = pointsValueCents,
                            pointsBalanceAfter = pointsRemaining,
                        )
                    }
                }
                .onFailure { t ->
                    _ui.update {
                        it.copy(processing = false, error = "Save failed: ${t.message}")
                    }
                }
        }
    }

    class Factory(private val ctx: Context, private val sl: ServiceLocator) :
        ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            CheckoutVm(ctx.applicationContext, sl) as T
    }
}
