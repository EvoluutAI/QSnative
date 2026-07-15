package com.getquick.posnative.ui.topup

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.getquick.posnative.ServiceLocator
import com.getquick.posnative.api.CustomerDto
import com.getquick.posnative.api.CustomerListItem
import com.getquick.posnative.api.LedgerEntryDto
import com.getquick.posnative.db.ActivityEntity
import com.getquick.posnative.db.RewardEntity
import com.getquick.posnative.util.dollarsToCents
import com.getquick.posnative.util.newUuid
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the confirm button does: add money, spend money, earn points, or redeem points. */
enum class BandMode { ADD_CREDIT, CHARGE, EARN, REDEEM }

data class TopUpUi(
    val keyfob: String? = null,
    val holderInput: String = "",
    val currentBalanceCents: Int = 0,
    val pointsBalance: Int = 0,        // loyalty points on the wristband
    val found: Boolean = false,
    val customer: CustomerDto? = null, // null = wristband has no profile bound to it
    val amount: String = "",
    val mode: BandMode = BandMode.ADD_CREDIT,
    val looking: Boolean = false,      // balance + activity lookup in flight
    val processing: Boolean = false,   // top-up/charge POST in flight
    val error: String? = null,
    val newBalanceCents: Int? = null,  // non-null once a money action succeeds (shows the result panel)
    val lastAddedCents: Int = 0,
    val lastActionCharge: Boolean = false,  // the completed action was a charge, not a top-up
    // Loyalty catalogs + selection
    val activities: List<ActivityEntity> = emptyList(),
    val rewards: List<RewardEntity> = emptyList(),
    val selectedActivityId: Int? = null,
    val selectedRewardId: Int? = null,
    // Points action result (parallel to newBalanceCents for money)
    val newPointsBalance: Int? = null,      // non-null once an earn/redeem succeeds
    val lastPointsDelta: Int = 0,           // signed: + earned, − redeemed
    val lastPointsLabel: String = "",       // the activity or reward name
    val entries: List<LedgerEntryDto> = emptyList(),  // activity statement (10, or all when expanded)
    val totalEntries: Int = 0,         // full count on the server
    val showingAll: Boolean = false,   // "See more" has been tapped
    val loadingMore: Boolean = false,
    // "Assign to Customer" picker (shown for an unassigned band)
    val pickerOpen: Boolean = false,
    val customers: List<CustomerListItem> = emptyList(),
    val customerQuery: String = "",
    val loadingCustomers: Boolean = false,
) {
    val amountCents: Int get() = dollarsToCents(amount)
    val canSubmit: Boolean get() = keyfob != null && amountCents > 0 && !processing && !looking

    /** Whether the confirm button is enabled — depends on the current mode. */
    val canAct: Boolean get() = keyfob != null && !processing && !looking && when (mode) {
        BandMode.ADD_CREDIT, BandMode.CHARGE -> amountCents > 0
        BandMode.EARN   -> selectedActivityId != null
        BandMode.REDEEM -> selectedRewardId != null
    }

    /** Points balance a redeemable reward must not exceed. */
    fun canAfford(pointsCost: Int): Boolean = pointsBalance >= pointsCost

    /** A money or points action just completed. */
    val actionDone: Boolean get() = newBalanceCents != null || newPointsBalance != null

    /** A wristband with no profile — whether brand new or created by an older top-up. */
    val needsEnrollment: Boolean get() = keyfob != null && !looking && customer == null

    /** More activity exists on the server than is currently shown. */
    val hasMoreActivity: Boolean get() = !showingAll && totalEntries > entries.size
}

private const val PREVIEW_LIMIT = 10     // last N shown by default
private const val FULL_LIMIT = 1000      // "See more" — the whole history (server-capped)

class TopUpVm(
    private val ctx: Context,
    private val sl: ServiceLocator,
) : ViewModel() {

    private val _ui = MutableStateFlow(TopUpUi())
    val ui = _ui.asStateFlow()

    init {
        // Keep the loyalty catalogs live from the cached catalog.
        viewModelScope.launch {
            sl.catalogRepo.observeActivities().collect { list ->
                _ui.update { it.copy(activities = list) }
            }
        }
        viewModelScope.launch {
            sl.catalogRepo.observeRewards().collect { list ->
                _ui.update { it.copy(rewards = list) }
            }
        }
    }

    /** A wristband was tapped. Capture the keyfob and pull its current balance. */
    fun onKeyfobScanned(keyfob: String) {
        if (keyfob.isBlank()) return
        // Ignore a re-read of the same wristband we're already showing (unless a top-up finished).
        if (keyfob == _ui.value.keyfob && !_ui.value.actionDone) return
        _ui.update {
            // Preserve the loyalty catalogs across the reset (they come from a Room flow).
            TopUpUi(keyfob = keyfob, looking = true, activities = it.activities, rewards = it.rewards)
        }
        loadWristband(keyfob)
    }

    /** Re-read a wristband after its profile was created elsewhere (the enroll screen). */
    fun reload(keyfob: String) {
        _ui.update { it.copy(keyfob = keyfob, looking = true, error = null) }
        loadWristband(keyfob)
    }

    /** Pull balance + the most recent [PREVIEW_LIMIT] activity entries. */
    private fun loadWristband(keyfob: String) {
        viewModelScope.launch {
            sl.accountRepo.ledger(keyfob, limit = PREVIEW_LIMIT)
                .onSuccess { r ->
                    _ui.update {
                        it.copy(
                            looking = false,
                            found = r.found,
                            customer = r.customer,
                            currentBalanceCents = r.balance_cents,
                            pointsBalance = r.points_balance,
                            holderInput = r.holder_name ?: "",
                            entries = r.entries,
                            totalEntries = r.total_entries,
                            showingAll = false,
                        )
                    }
                }
                .onFailure { t ->
                    _ui.update { it.copy(looking = false, error = "Couldn't read wristband: ${t.message}") }
                }
        }
    }

    /** "See more" — pull the customer's full activity history. */
    fun seeMoreActivity() {
        val keyfob = _ui.value.keyfob ?: return
        if (_ui.value.loadingMore || _ui.value.showingAll) return
        viewModelScope.launch {
            _ui.update { it.copy(loadingMore = true) }
            sl.accountRepo.ledger(keyfob, limit = FULL_LIMIT)
                .onSuccess { r ->
                    _ui.update {
                        it.copy(loadingMore = false, showingAll = true,
                            entries = r.entries, totalEntries = r.total_entries)
                    }
                }
                .onFailure { t ->
                    _ui.update { it.copy(loadingMore = false, error = "Couldn't load history: ${t.message}") }
                }
        }
    }

    /** Quick-tap a preset amount. */
    fun applyQuick(cents: Int) = _ui.update {
        it.copy(amount = String.format("%.2f", cents / 100.0), error = null)
    }

    /** Free-text custom amount ("the bar"). Digits and one decimal point only. */
    fun setAmount(s: String) = _ui.update {
        it.copy(amount = s.filter { c -> c.isDigit() || c == '.' }, error = null)
    }

    fun setMode(mode: BandMode) = _ui.update { it.copy(mode = mode, error = null) }

    fun setHolder(s: String) = _ui.update { it.copy(holderInput = s) }

    fun selectActivity(id: Int) = _ui.update { it.copy(selectedActivityId = id, error = null) }

    fun selectReward(id: Int) = _ui.update { it.copy(selectedRewardId = id, error = null) }

    /** Confirm button — top up, charge, earn, or redeem, per [TopUpUi.mode]. */
    fun submit() {
        when (_ui.value.mode) {
            BandMode.ADD_CREDIT -> addCredit()
            BandMode.CHARGE     -> chargeBand()
            BandMode.EARN       -> earnPoints()
            BandMode.REDEEM     -> redeemReward()
        }
    }

    private fun addCredit() {
        val state = _ui.value
        val keyfob = state.keyfob ?: return
        if (state.amountCents <= 0) {
            _ui.update { it.copy(error = "Choose an amount to add.") }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(processing = true, error = null) }
            sl.accountRepo.topUp(
                keyfob = keyfob,
                amountCents = state.amountCents,
                holderName = state.holderInput,
            ).onSuccess { resp ->
                _ui.update {
                    it.copy(
                        processing = false,
                        newBalanceCents = resp.balance_cents,
                        currentBalanceCents = resp.balance_cents,
                        lastAddedCents = resp.amount_cents,
                        lastActionCharge = false,
                        holderInput = resp.holder_name ?: it.holderInput,
                        found = true,
                    )
                }
            }.onFailure { t ->
                _ui.update { it.copy(processing = false, error = "Top-up failed: ${t.message}") }
            }
        }
    }

    /** Debit the band — the customer spends their stored value. Runs a tab if short. */
    private fun chargeBand() {
        val state = _ui.value
        val keyfob = state.keyfob ?: return
        val amount = state.amountCents
        if (amount <= 0) {
            _ui.update { it.copy(error = "Enter an amount to charge.") }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(processing = true, error = null) }
            sl.accountRepo.charge(keyfob, amount, newUuid(), note = "Staff charge")
                .onSuccess { resp ->
                    if (resp.ok) {
                        _ui.update {
                            it.copy(
                                processing = false,
                                newBalanceCents = resp.balance_cents,
                                currentBalanceCents = resp.balance_cents,
                                lastAddedCents = amount,
                                lastActionCharge = true,
                                found = true,
                            )
                        }
                    } else {
                        val msg = when (resp.error) {
                            "tab_limit_reached" -> "Over the tab limit — settle up first."
                            "wristband_inactive"     -> "That wristband is inactive."
                            "wristband_not_found"    -> "That wristband doesn't exist. Top it up first."
                            else                 -> "Charge declined."
                        }
                        _ui.update { it.copy(processing = false, error = msg) }
                    }
                }
                .onFailure { t ->
                    _ui.update { it.copy(processing = false, error = "Charge failed: ${t.message}") }
                }
        }
    }

    /** Award the selected activity's points to the wristband. */
    private fun earnPoints() {
        val state = _ui.value
        val keyfob = state.keyfob ?: return
        val activityId = state.selectedActivityId
        if (activityId == null) {
            _ui.update { it.copy(error = "Pick an activity to award.") }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(processing = true, error = null) }
            sl.accountRepo.earn(keyfob, activityId)
                .onSuccess { resp ->
                    if (resp.ok) {
                        _ui.update {
                            it.copy(
                                processing = false,
                                newPointsBalance = resp.points_balance,
                                pointsBalance = resp.points_balance,
                                lastPointsDelta = resp.points_awarded,
                                lastPointsLabel = resp.activity_name ?: "Points",
                                found = true,
                            )
                        }
                    } else {
                        val msg = when (resp.error) {
                            "activity_inactive"  -> "That activity is no longer active."
                            "activity_not_found" -> "That activity no longer exists."
                            else                 -> "Couldn't award points."
                        }
                        _ui.update { it.copy(processing = false, error = msg) }
                    }
                }
                .onFailure { t ->
                    _ui.update { it.copy(processing = false, error = "Earn failed: ${t.message}") }
                }
        }
    }

    /** Redeem the selected reward against the wristband's points. */
    private fun redeemReward() {
        val state = _ui.value
        val keyfob = state.keyfob ?: return
        val rewardId = state.selectedRewardId
        if (rewardId == null) {
            _ui.update { it.copy(error = "Pick a reward to redeem.") }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(processing = true, error = null) }
            sl.accountRepo.redeem(keyfob, rewardId)
                .onSuccess { resp ->
                    if (resp.ok) {
                        _ui.update {
                            it.copy(
                                processing = false,
                                newPointsBalance = resp.points_balance,
                                pointsBalance = resp.points_balance,
                                lastPointsDelta = -resp.points_spent,
                                lastPointsLabel = resp.reward_name ?: "Reward",
                                found = true,
                            )
                        }
                    } else {
                        val msg = when (resp.error) {
                            "insufficient_points" -> "Not enough points for that reward."
                            "reward_inactive"     -> "That reward is no longer active."
                            "reward_not_found"    -> "That reward no longer exists."
                            else                  -> "Couldn't redeem."
                        }
                        _ui.update { it.copy(processing = false, error = msg) }
                    }
                }
                .onFailure { t ->
                    _ui.update { it.copy(processing = false, error = "Redeem failed: ${t.message}") }
                }
        }
    }

    /** Manager/admin: void a charge in the activity list — refunds the band, then reload. */
    fun voidEntry(ledgerId: Int) {
        val keyfob = _ui.value.keyfob ?: return
        viewModelScope.launch {
            _ui.update { it.copy(looking = true, error = null) }
            sl.accountRepo.voidCharge(keyfob, ledgerId)
                .onSuccess { reload(keyfob) }
                .onFailure { t -> _ui.update { it.copy(looking = false, error = "Void failed: ${t.message}") } }
        }
    }

    // ---- "Assign to Customer" picker (unassigned band → link an existing customer) ----

    fun openCustomerPicker() {
        _ui.update { it.copy(pickerOpen = true, customerQuery = "", error = null) }
        loadCustomers("")
    }

    fun closeCustomerPicker() = _ui.update { it.copy(pickerOpen = false) }

    fun setCustomerQuery(q: String) {
        _ui.update { it.copy(customerQuery = q) }
        loadCustomers(q)
    }

    private fun loadCustomers(q: String) {
        viewModelScope.launch {
            _ui.update { it.copy(loadingCustomers = true) }
            sl.accountRepo.listCustomers(q)
                .onSuccess { list -> _ui.update { it.copy(loadingCustomers = false, customers = list) } }
                .onFailure { t -> _ui.update { it.copy(loadingCustomers = false, error = "Couldn't load customers: ${t.message}") } }
        }
    }

    /** Link the tapped wristband to an existing customer. */
    fun assignCustomer(customerId: Int) {
        val keyfob = _ui.value.keyfob ?: return
        viewModelScope.launch {
            _ui.update { it.copy(processing = true, error = null) }
            sl.accountRepo.assignCustomer(keyfob, customerId)
                .onSuccess { resp ->
                    if (resp.ok) {
                        _ui.update { it.copy(processing = false, pickerOpen = false) }
                        reload(keyfob)   // pull the freshly-bound profile
                    } else {
                        val msg = when (resp.error) {
                            "customer_already_has_band" -> "That customer already has a wristband."
                            "band_taken"                -> "This band already belongs to someone else."
                            "customer_not_found"        -> "That customer no longer exists."
                            else                        -> "Couldn't assign this band."
                        }
                        _ui.update { it.copy(processing = false, error = msg) }
                    }
                }
                .onFailure { t -> _ui.update { it.copy(processing = false, error = "Assign failed: ${t.message}") } }
        }
    }

    /** Dismiss the success panel and return to this wristband's profile view, refreshed. */
    fun continueOnProfile() {
        val keyfob = _ui.value.keyfob ?: return
        _ui.update {
            it.copy(
                newBalanceCents = null, newPointsBalance = null,
                lastAddedCents = 0, lastPointsDelta = 0, lastPointsLabel = "",
                selectedActivityId = null, selectedRewardId = null,
                error = null,
            )
        }
        reload(keyfob)   // pull the updated balance / points / activity
    }

    /** Clear everything to top up a different wristband (keep the loyalty catalogs). */
    fun reset() = _ui.update { TopUpUi(activities = it.activities, rewards = it.rewards) }

    class Factory(private val ctx: Context, private val sl: ServiceLocator) :
        ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            TopUpVm(ctx.applicationContext, sl) as T
    }
}
