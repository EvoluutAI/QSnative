package com.getquick.posnative.ui.checkout

import android.content.Context
import java.io.IOException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.getquick.posnative.ServiceLocator
import com.getquick.posnative.api.CustomerListItem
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

enum class PayMethod { CASH, TAP_TO_PAY }   // TAP_TO_PAY = RFID stored-value tag

data class CheckoutUi(
    val cart: List<CartLine> = emptyList(),
    val method: PayMethod = PayMethod.TAP_TO_PAY,   // tap-only software
    val tendered: String = "",
    val processing: Boolean = false,
    val completed: Boolean = false,
    val error: String? = null,
    val didSync: Boolean = false,
    val saleId: String? = null,
    /** Tag UID id read from an RFID/NFC tap (null until a tag is scanned). */
    val scannedTagUid: String? = null,
    val tagBalanceCents: Int? = null,     // null = not looked up yet
    val tagFound: Boolean = false,
    val lookingBalance: Boolean = false,
    val tagBalanceAfterCents: Int? = null,  // remaining balance after a successful charge
    /** Stable across retries so an RFID charge can't double-debit. */
    val pendingSaleId: String? = null,
    /** Money already owed on the scanned tag (its running tab), from the account lookup. */
    val tagOutstandingCents: Int = 0,
    /** Max a customer may owe (synced from settings); charging/parking is blocked once over it. */
    val tabLimitCents: Int = 20000,
    /** Scanned tag's customer name, when known. */
    val customerName: String? = null,
    /** True when the scanned tag is linked to a customer profile (AccountDto.customer != null). */
    val tagHasCustomer: Boolean = false,
    // ---- "Assign to Customer" picker (shown for an unassigned tag) ----
    val showCustomerPicker: Boolean = false,
    val customerQuery: String = "",
    val customerResults: List<CustomerListItem> = emptyList(),
    val loadingCustomers: Boolean = false,
) {
    val subtotalCents  get() = cart.sumOf { it.lineTotalCents }
    val totalCents     get() = subtotalCents
    val tenderedCents  get() = dollarsToCents(tendered)
    val changeCents    get() = (tenderedCents - totalCents).coerceAtLeast(0)
    val sufficientCash get() = method != PayMethod.CASH || tenderedCents >= totalCents
    /** For RFID: a tag is scanned and its balance is known. A short balance runs a tab
     *  (server-capped), so we no longer require it to cover the total. */
    val rfidReady get() = scannedTagUid != null && tagBalanceCents != null

    /** True when charging the full total will push the tag into a tab (outstanding). */
    val willRunTab get() = tagBalanceCents != null && tagBalanceCents < totalCents

    /** The scanned tag is OVER the outstanding cap — block charging AND parking until settled below it. */
    val overCap get() = tagOutstandingCents > tabLimitCents

    /** A scanned, finished-looking tag with no customer profile — must be assigned before charging. */
    val needsAssignment get() = scannedTagUid != null && !lookingBalance && !tagHasCustomer
}

class CheckoutVm(
    private val ctx: Context,
    private val sl: ServiceLocator,
) : ViewModel() {

    private val _ui = MutableStateFlow(CheckoutUi(cart = CartBridge.peek()))
    val ui = _ui.asStateFlow()

    /** An RFID/NFC tag was tapped. Capture its tagUid id and pull its balance. */
    fun onTagScanned(tagUid: String) {
        if (tagUid.isBlank()) return
        if (tagUid == _ui.value.scannedTagUid) return
        _ui.update {
            // A different tag is a different sale — drop any pending charge id so it can't
            // replay a prior tag's charge (charge.php dedupes by transaction_id alone, so a
            // reused id would no-op on the new tag and record a paid sale that never debited it).
            it.copy(scannedTagUid = tagUid, error = null, lookingBalance = true,
                tagBalanceCents = null, tagFound = false, tagHasCustomer = false,
                pendingSaleId = null)
        }
        lookupTag(tagUid)
    }

    /** Re-read a tag after its profile was created/bound elsewhere (enroll screen or picker). */
    fun reload(tagUid: String) {
        _ui.update { it.copy(scannedTagUid = tagUid, error = null, lookingBalance = true) }
        lookupTag(tagUid)
    }

    /** Pull the tag's balance + whether a customer is linked. */
    private fun lookupTag(tagUid: String) {
        viewModelScope.launch {
            val cap = sl.session.tabLimitCents()
            sl.accountRepo.lookup(tagUid)
                .onSuccess { acct ->
                    _ui.update {
                        it.copy(lookingBalance = false, tagFound = acct.found,
                            tagBalanceCents = acct.balance_cents,
                            tagOutstandingCents = acct.outstanding_cents,
                            tabLimitCents = cap,
                            tagHasCustomer = acct.customer != null,
                            customerName = acct.customer?.name ?: acct.holder_name)
                    }
                }
                .onFailure { t ->
                    // A connection failure is already shown by the app-wide offline banner — don't
                    // surface the raw "Failed to connect to <ip>:<port>" string. Only a non-network
                    // cause gets a plain message.
                    val msg = if (t is IOException) null else "Couldn't read the tag. Please try again."
                    _ui.update { it.copy(lookingBalance = false, error = msg) }
                }
        }
    }

    /** Clear the scanned tag to tap a different one. Also drop any pending charge id so the
     *  next tag starts a fresh sale (see onTagScanned — prevents a cross-tag charge replay). */
    fun clearTag() = _ui.update {
        it.copy(scannedTagUid = null, tagBalanceCents = null, tagFound = false,
            lookingBalance = false, error = null,
            tagOutstandingCents = 0, customerName = null, tagHasCustomer = false,
            showCustomerPicker = false, pendingSaleId = null)
    }

    fun complete() {
        val state = _ui.value
        if (state.cart.isEmpty()) return
        if (state.method == PayMethod.TAP_TO_PAY) {
            if (state.scannedTagUid == null) {
                _ui.update { it.copy(error = "Tap an RFID tag to continue.") }
                return
            }
            if (state.lookingBalance) {
                _ui.update { it.copy(error = "Reading tag balance…") }
                return
            }
            if (state.needsAssignment) {
                _ui.update { it.copy(error = "Not Assigned — register or enroll a customer for this tag first.") }
                return
            }
            if (!state.rfidReady) {
                _ui.update { it.copy(error = "Tag balance is too low for this sale.") }
                return
            }
            if (state.overCap) {
                _ui.update { it.copy(error = "Over the open-ticket cap — owes ${state.tagOutstandingCents.formatMoney()} " +
                    "of ${state.tabLimitCents.formatMoney()} max. Settle below the cap before charging.") }
                return
            }
        }
        if (state.method == PayMethod.CASH && !state.sufficientCash) {
            _ui.update { it.copy(error = "Cash tendered is less than the total.") }
            return
        }

        runSale()
    }

    /**
     * Charge the scanned tag for the full cart total and record the itemized sale, then sync.
     * A short balance runs the tag negative — that negative balance IS the customer's open
     * ticket. Called by [complete] after its guards pass.
     */
    private fun runSale() {
        viewModelScope.launch {
            val state = _ui.value
            // Reuse a stable id across retries so an RFID charge is never double-applied.
            val saleId = state.pendingSaleId ?: newUuid()
            _ui.update { it.copy(processing = true, error = null, pendingSaleId = saleId) }

            val cents  = state.totalCents
            val payType = when (state.method) {
                PayMethod.CASH -> "cash"
                PayMethod.TAP_TO_PAY -> "rfid"
            }
            val userId = sl.session.userId()
            val userName = sl.session.userName().ifBlank { null }

            // For RFID: debit the tag for the full total — authoritative, online.
            // Keyed off saleId, so a retry replays as a no-op. (Points are never a tender:
            // customers cannot pay for a sale with points — they redeem points for rewards.)
            var balanceAfter: Int? = null
            if (state.method == PayMethod.TAP_TO_PAY) {
                val tagUid = state.scannedTagUid!!
                val res = sl.accountRepo.charge(tagUid, cents, saleId, note = "RFID $tagUid")
                val chargeOk = res.getOrNull()
                if (res.isFailure) {
                    _ui.update { it.copy(processing = false,
                        error = "Tag charge failed: ${res.exceptionOrNull()?.message}. Try again.") }
                    return@launch
                }
                if (chargeOk == null || !chargeOk.ok) {
                    val bal = chargeOk?.balance_cents
                    val msg = when (chargeOk?.error) {
                        "tab_limit_reached"  -> "Over the open-ticket cap — settle up before charging more."
                        "insufficient_funds" -> "Insufficient balance — tag has ${bal?.formatMoney() ?: "no funds"}."
                        "tag_not_found"     -> "Not Assigned — register or enroll a customer for this tag first."
                        "tag_inactive"      -> "That tag is inactive."
                        else                  -> "Tag charge declined."
                    }
                    _ui.update { it.copy(processing = false,
                        tagBalanceCents = bal ?: it.tagBalanceCents, error = msg) }
                    return@launch
                }
                balanceAfter = chargeOk.balance_cents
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
                notes = if (state.method == PayMethod.TAP_TO_PAY) "RFID ${state.scannedTagUid}" else null,
                // Post-charge balance below zero means the tag left this sale on a tab (owes).
                tabOwedAfterCents = balanceAfter?.let { if (it < 0) -it else null },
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

            sl.saleRepo.completeSale(sale, lines)
                .onSuccess { didSync ->
                    CartBridge.take()  // clears the handed-off cart
                    _ui.update {
                        it.copy(
                            processing = false,
                            completed = true,
                            didSync = didSync,
                            saleId = saleId,
                            tagBalanceAfterCents = balanceAfter,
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

    // ---- "Assign to Customer" picker (unassigned tag → link an existing customer) ----

    fun openCustomerPicker() {
        _ui.update { it.copy(showCustomerPicker = true, customerQuery = "", error = null) }
        loadCustomers("")
    }

    fun closeCustomerPicker() = _ui.update { it.copy(showCustomerPicker = false) }

    fun setCustomerQuery(q: String) {
        _ui.update { it.copy(customerQuery = q) }
        loadCustomers(q)
    }

    private fun loadCustomers(q: String) {
        viewModelScope.launch {
            _ui.update { it.copy(loadingCustomers = true) }
            sl.accountRepo.listCustomers(q)
                .onSuccess { list -> _ui.update { it.copy(loadingCustomers = false, customerResults = list) } }
                .onFailure { t -> _ui.update { it.copy(loadingCustomers = false, error = "Couldn't load customers: ${t.message}") } }
        }
    }

    /** Link the scanned tag to an existing customer, then re-look-up so the block clears. */
    fun assignCustomer(customerId: Int) {
        val tagUid = _ui.value.scannedTagUid ?: return
        viewModelScope.launch {
            _ui.update { it.copy(processing = true, error = null) }
            sl.accountRepo.assignCustomer(tagUid, customerId)
                .onSuccess { resp ->
                    if (resp.ok) {
                        _ui.update { it.copy(processing = false, showCustomerPicker = false) }
                        reload(tagUid)   // pull the freshly-bound profile → tagHasCustomer becomes true
                    } else {
                        val msg = when (resp.error) {
                            "customer_already_has_tag" -> "That customer already has a tag."
                            "tag_taken"                -> "This tag already belongs to someone else."
                            "customer_not_found"        -> "That customer no longer exists."
                            else                        -> "Couldn't assign this tag."
                        }
                        _ui.update { it.copy(processing = false, error = msg) }
                    }
                }
                .onFailure { t -> _ui.update { it.copy(processing = false, error = "Assign failed: ${t.message}") } }
        }
    }

    class Factory(private val ctx: Context, private val sl: ServiceLocator) :
        ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            CheckoutVm(ctx.applicationContext, sl) as T
    }
}
