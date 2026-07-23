package com.getquick.posnative.ui.checkout

import android.content.Context
import java.io.IOException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.getquick.posnative.ServiceLocator
import com.getquick.posnative.api.ApiException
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
    /** Coins on the scanned tag, from the account lookup. */
    val tagPointsBalance: Int = 0,
    val tagPointsAfter: Int? = null,        // coins left after a successful coin payment
    /** Stable across retries so an RFID charge can't double-debit. */
    val pendingSaleId: String? = null,
    /** Money already owed on the scanned tag (its running tab), from the account lookup. */
    val tagOutstandingCents: Int = 0,
    /** Max a customer may owe (synced from settings); charging/parking is blocked once over it. */
    val tabLimitCents: Int = 20000,
    /** Coin payments are switched on (synced from settings). */
    val coinsEnabled: Boolean = false,
    /** Staff may split one sale between coins and money; off = coins must cover the whole sale. */
    val coinsPartialEnabled: Boolean = false,
    /** Cents one coin is worth (synced from settings). */
    val centsPerPoint: Int = 1,
    /** Coins staff chose to put toward this sale. */
    val coinsApplied: Int = 0,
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
    /** For RFID: a tag is scanned and the lookup came back. A short balance runs a tab
     *  (server-capped), so we no longer require it to cover the total. */
    val rfidReady get() = scannedTagUid != null && tagBalanceCents != null

    /** Coins needed to cover the whole sale. Rounded UP so they never leave a stray cent owed. */
    val coinsForFullSale get() = if (totalCents <= 0) 0 else (totalCents + centsPerPoint - 1) / centsPerPoint

    /** Most coins this sale can take from this customer — never more than it needs or they hold. */
    val maxCoins get() = minOf(tagPointsBalance, coinsForFullSale)

    /** The customer holds enough coins to pay for the whole sale. */
    val coinsCoverSale get() = tagPointsBalance >= coinsForFullSale

    /** Offer coins only once a tag with coins on it has been read, and only if they're switched on. */
    val coinsOffered get() = coinsEnabled && rfidReady && tagFound && tagPointsBalance > 0 && totalCents > 0

    /** Cash value of the applied coins. Rounding up can overshoot the total, which is why the
     *  money still due is floored at zero rather than turning into change. */
    val coinsValueCents get() = coinsApplied * centsPerPoint
    val remainderCents  get() = (totalCents - coinsValueCents).coerceAtLeast(0)

    /** True when charging the money still due will push the tag into a tab (outstanding). */
    val willRunTab get() = tagBalanceCents != null && tagBalanceCents < remainderCents

    /** The scanned tag is OVER the outstanding cap. */
    val overCap get() = tagOutstandingCents > tabLimitCents

    /** …and that only stops the sale while money is still due — coins never touch the balance,
     *  so a sale the coins cover in full goes through however much the customer owes. */
    val overCapBlocks get() = overCap && remainderCents > 0

    /** A scanned, finished-looking tag with no customer profile — must be assigned before charging. */
    val needsAssignment get() = scannedTagUid != null && !lookingBalance && !tagHasCustomer
}

class CheckoutVm(
    private val ctx: Context,
    private val sl: ServiceLocator,
) : ViewModel() {

    private val _ui = MutableStateFlow(CheckoutUi(cart = CartBridge.peek()))
    val ui = _ui.asStateFlow()

    /** Coins already taken against [CheckoutUi.pendingSaleId]. There is no way to hand them back,
     *  so a retry after a failed money leg has to offer the same count again — dropping it would
     *  charge the customer the full total on top of the coins they already paid. */
    private var committedCoins = 0

    /** An RFID/NFC tag was tapped. Capture its tagUid id and pull its balance. */
    fun onTagScanned(tagUid: String) {
        if (tagUid.isBlank()) return
        if (tagUid == _ui.value.scannedTagUid) return
        committedCoins = 0
        _ui.update {
            // A different tag is a different sale — drop any pending charge id so it can't
            // replay a prior tag's charge (charge.php dedupes by transaction_id alone, so a
            // reused id would no-op on the new tag and record a paid sale that never debited it).
            it.copy(scannedTagUid = tagUid, error = null, lookingBalance = true,
                tagBalanceCents = null, tagFound = false, tagHasCustomer = false,
                tagPointsBalance = 0, coinsApplied = 0, pendingSaleId = null)
        }
        lookupTag(tagUid)
    }

    /** Re-read a tag after its profile was created/bound elsewhere (enroll screen or picker). */
    fun reload(tagUid: String) {
        _ui.update { it.copy(scannedTagUid = tagUid, error = null, lookingBalance = true) }
        lookupTag(tagUid)
    }

    /** Pull the tag's money and coin balances + whether a customer is linked. */
    private fun lookupTag(tagUid: String) {
        viewModelScope.launch {
            val cap = sl.session.tabLimitCents()
            val coinsOn = sl.session.pointsTenderEnabled()
            val partialOn = sl.session.pointsPartialEnabled()
            val rate = sl.session.centsPerPoint()
            sl.accountRepo.lookup(tagUid)
                .onSuccess { acct ->
                    _ui.update {
                        it.copy(lookingBalance = false, tagFound = acct.found,
                            tagBalanceCents = acct.balance_cents,
                            tagOutstandingCents = acct.outstanding_cents,
                            tagPointsBalance = acct.points_balance,
                            tabLimitCents = cap,
                            coinsEnabled = coinsOn, coinsPartialEnabled = partialOn,
                            centsPerPoint = rate, coinsApplied = 0,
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
    fun clearTag() {
        committedCoins = 0
        _ui.update {
            it.copy(scannedTagUid = null, tagBalanceCents = null, tagFound = false,
                lookingBalance = false, error = null,
                tagOutstandingCents = 0, customerName = null, tagHasCustomer = false,
                tagPointsBalance = 0, coinsApplied = 0,
                showCustomerPicker = false, pendingSaleId = null)
        }
    }

    /** Put coins toward the sale, capped at what it needs and what the customer holds. */
    fun setCoins(coins: Int) = _ui.update { it.copy(coinsApplied = coins.coerceIn(0, it.maxCoins), error = null) }

    /** All-or-nothing shortcut: hand over every coin this sale can use. */
    fun useAllCoins() = _ui.update { it.copy(coinsApplied = it.maxCoins, error = null) }

    fun clearCoins() = _ui.update { it.copy(coinsApplied = 0, error = null) }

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
                _ui.update { it.copy(error = "Couldn't read this tag. Tap it again.") }
                return
            }
            if (state.overCapBlocks) {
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
     * Take payment for the cart and record the itemized sale, then sync. Coins go first: there is
     * no endpoint that hands them back, so the leg that CAN be safely retried — the money charge,
     * idempotent by the shared saleId — has to be the one that runs last. Whatever the coins don't
     * cover is charged to the tag; a short balance runs it negative, and that negative balance IS
     * the customer's open ticket. Called by [complete] after its guards pass.
     */
    private fun runSale() {
        viewModelScope.launch {
            val state = _ui.value
            // Reuse a stable id across retries so neither leg is ever applied twice.
            val saleId = state.pendingSaleId ?: newUuid()
            _ui.update { it.copy(processing = true, error = null, pendingSaleId = saleId) }

            val cents  = state.totalCents
            val userId = sl.session.userId()
            val userName = sl.session.userName().ifBlank { null }
            // A retry after a half-finished sale spends the coins that were already taken, not
            // whatever the panel now reads — otherwise the customer pays for the sale twice.
            val coins = if (state.method == PayMethod.TAP_TO_PAY)
                committedCoins.takeIf { it > 0 } ?: state.coinsApplied else 0

            var coinsValueCents = 0
            var coinsLeft: Int? = null
            var balanceAfter: Int? = null
            if (state.method == PayMethod.TAP_TO_PAY) {
                val tagUid = state.scannedTagUid!!

                if (coins > 0) {
                    val res = sl.accountRepo.spendPoints(tagUid, coins, saleId, cents)
                    val spend = res.getOrNull()
                    if (res.isFailure) {
                        val msg = when ((res.exceptionOrNull() as? ApiException)?.error) {
                            "points_not_spendable" -> "Coin payments are switched off. Charge this sale to the tag instead."
                            else -> "Couldn't take the coins — nothing was charged. Try again."
                        }
                        _ui.update { it.copy(processing = false, error = msg) }
                        return@launch
                    }
                    if (spend == null || !spend.ok) {
                        val msg = when (spend?.error) {
                            "insufficient_points" -> "Not enough coins for this sale."
                            "partial_not_allowed" -> "Coins have to cover the whole sale — this one takes " +
                                "${spend.points_required ?: state.coinsForFullSale}."
                            "points_exceed_total" -> "That's more coins than this sale needs."
                            "tag_not_found"       -> "Not Assigned — register or enroll a customer for this tag first."
                            "tag_inactive"        -> "That tag is inactive."
                            else                  -> "Coin payment declined."
                        }
                        // points_exceed_total is the one decline that carries no balance, and its
                        // default zero would wrongly show the customer as having no coins left.
                        val left = if (spend != null && spend.error != "points_exceed_total") spend.points_balance else null
                        _ui.update { it.copy(processing = false,
                            tagPointsBalance = left ?: it.tagPointsBalance, error = msg) }
                        return@launch
                    }
                    // Spent now, and unspendable. Hold the count for a retry and show what was
                    // actually taken, which on a replay is the original count, not the current one.
                    committedCoins = spend.points_spent
                    coinsValueCents = spend.value_cents
                    coinsLeft = spend.points_balance
                    _ui.update { it.copy(coinsApplied = spend.points_spent) }
                }

                // The tag pays whatever the coins didn't — authoritative, online, keyed off saleId
                // so a retry replays as a no-op. The rate the server applied wins over the local
                // one; a zero remainder skips the call outright, as charge refuses an empty amount.
                val remainder = (cents - coinsValueCents).coerceAtLeast(0)
                if (remainder > 0) {
                    val res = sl.accountRepo.charge(tagUid, remainder, saleId, note = "RFID $tagUid")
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
            }

            val payType = when {
                state.method == PayMethod.CASH -> "cash"
                coins <= 0                     -> "rfid"
                coinsValueCents >= cents       -> "points"
                else                           -> "split"
            }

            val sale = SaleEntity(
                id = saleId,
                deviceId = deviceId(ctx),
                userId = userId,
                status = "paid",
                paymentType = payType,
                subtotalCents = cents,
                // Never reduced by the coin portion — every revenue report sums this column.
                totalCents = cents,
                cashReceivedCents = if (state.method == PayMethod.CASH) state.tenderedCents else null,
                cashChangeCents   = if (state.method == PayMethod.CASH) state.changeCents else null,
                pointsSpent       = coins.takeIf { it > 0 },
                pointsValueCents  = coinsValueCents.takeIf { coins > 0 },
                clientCreatedAt = isoUtcNow(),
                cashierName = userName,
                notes = if (state.method == PayMethod.TAP_TO_PAY) "RFID ${state.scannedTagUid}" else null,
                // Post-charge balance below zero means the tag left this sale on a tab (owes).
                // Coins never touch the balance, so a sale they covered leaves nothing owed.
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
                            // No money leg means the balance is the one we already read.
                            tagBalanceAfterCents = balanceAfter ?: it.tagBalanceCents,
                            tagPointsAfter = coinsLeft,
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
