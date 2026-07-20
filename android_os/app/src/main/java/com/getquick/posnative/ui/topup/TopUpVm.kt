package com.getquick.posnative.ui.topup

import android.content.Context
import java.io.IOException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.getquick.posnative.ServiceLocator
import com.getquick.posnative.api.CustomerDto
import com.getquick.posnative.api.CustomerListItem
import com.getquick.posnative.api.LedgerEntryDto
import com.getquick.posnative.api.PointsEntryDto
import com.getquick.posnative.db.ActivityEntity
import com.getquick.posnative.db.RewardEntity
import com.getquick.posnative.util.dollarsToCents
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the confirm button does: add money, earn points, or redeem points.
 *  (There is no ad-hoc "charge an amount" here — customers are only ever billed for specific,
 *  itemized items through checkout, which is what grows their open ticket.) */
enum class TagMode { ADD_CREDIT, EARN, REDEEM }

data class TopUpUi(
    val tagUid: String? = null,
    val holderInput: String = "",
    val currentBalanceCents: Int = 0,
    val outstandingCents: Int = 0,     // server-authoritative amount owed (a running tab)
    val pointsBalance: Int = 0,        // loyalty points on the tag
    val found: Boolean = false,
    val customer: CustomerDto? = null, // null = tag has no profile bound to it
    val amount: String = "",
    val mode: TagMode = TagMode.ADD_CREDIT,
    val looking: Boolean = false,      // balance + activity lookup in flight
    val processing: Boolean = false,   // top-up POST in flight
    val error: String? = null,
    val newBalanceCents: Int? = null,  // non-null once a top-up succeeds (shows the result panel)
    val lastAddedCents: Int = 0,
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
    // Loyalty history (earn/redeem/adjust) — shown in a collapsible "Points history" list.
    val pointsEntries: List<PointsEntryDto> = emptyList(),
    val totalPointsEntries: Int = 0,   // full points count on the server (list may be capped at 200)
    // "Assign to Customer" picker (shown for an unassigned tag)
    val pickerOpen: Boolean = false,
    val customers: List<CustomerListItem> = emptyList(),
    val customerQuery: String = "",
    val loadingCustomers: Boolean = false,
) {
    val amountCents: Int get() = dollarsToCents(amount)
    val canSubmit: Boolean get() = tagUid != null && amountCents > 0 && !processing && !looking

    /** Whether the confirm button is enabled — depends on the current mode. */
    val canAct: Boolean get() = tagUid != null && !processing && !looking && when (mode) {
        TagMode.ADD_CREDIT -> amountCents > 0
        TagMode.EARN   -> selectedActivityId != null
        TagMode.REDEEM -> selectedRewardId != null
    }

    /** Points balance a redeemable reward must not exceed. */
    fun canAfford(pointsCost: Int): Boolean = pointsBalance >= pointsCost

    /** A money or points action just completed. */
    val actionDone: Boolean get() = newBalanceCents != null || newPointsBalance != null

    /** A tag with no profile — whether brand new or created by an older top-up. */
    val needsEnrollment: Boolean get() = tagUid != null && !looking && customer == null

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

    /** A tag was tapped. Capture the tagUid and pull its current balance. */
    fun onTagScanned(tagUid: String) {
        if (tagUid.isBlank()) return
        // Ignore a re-read of the same tag we're already showing (unless a top-up finished).
        if (tagUid == _ui.value.tagUid && !_ui.value.actionDone) return
        _ui.update {
            // Preserve the loyalty catalogs across the reset (they come from a Room flow).
            TopUpUi(tagUid = tagUid, looking = true, activities = it.activities, rewards = it.rewards)
        }
        loadTag(tagUid)
    }

    /** Re-read a tag after its profile was created elsewhere (the enroll screen). */
    fun reload(tagUid: String) {
        _ui.update { it.copy(tagUid = tagUid, looking = true, error = null) }
        loadTag(tagUid)
    }

    /** Pull balance + the most recent [PREVIEW_LIMIT] activity entries. */
    private fun loadTag(tagUid: String) {
        viewModelScope.launch {
            sl.accountRepo.ledger(tagUid, limit = PREVIEW_LIMIT)
                .onSuccess { r ->
                    _ui.update {
                        it.copy(
                            looking = false,
                            found = r.found,
                            customer = r.customer,
                            currentBalanceCents = r.balance_cents,
                            outstandingCents = r.outstanding_cents,
                            pointsBalance = r.points_balance,
                            holderInput = r.holder_name ?: "",
                            entries = r.entries,
                            totalEntries = r.total_entries,
                            showingAll = false,
                            pointsEntries = r.points_entries,
                            totalPointsEntries = r.total_points_entries,
                        )
                    }
                }
                .onFailure { t ->
                    // The offline banner already covers a connection failure — don't leak the raw
                    // "Failed to connect to <ip>:<port>" string. Only a non-network cause is shown.
                    val msg = if (t is IOException) null else "Couldn't read the tag. Please try again."
                    _ui.update { it.copy(looking = false, error = msg) }
                }
        }
    }

    /** "See more" — pull the customer's full activity history. */
    fun seeMoreActivity() {
        val tagUid = _ui.value.tagUid ?: return
        if (_ui.value.loadingMore || _ui.value.showingAll) return
        viewModelScope.launch {
            _ui.update { it.copy(loadingMore = true) }
            sl.accountRepo.ledger(tagUid, limit = FULL_LIMIT)
                .onSuccess { r ->
                    _ui.update {
                        it.copy(loadingMore = false, showingAll = true,
                            entries = r.entries, totalEntries = r.total_entries,
                            outstandingCents = r.outstanding_cents,
                            pointsEntries = r.points_entries,
                            totalPointsEntries = r.total_points_entries)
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

    fun setMode(mode: TagMode) = _ui.update { it.copy(mode = mode, error = null) }

    fun setHolder(s: String) = _ui.update { it.copy(holderInput = s) }

    fun selectActivity(id: Int) = _ui.update { it.copy(selectedActivityId = id, error = null) }

    fun selectReward(id: Int) = _ui.update { it.copy(selectedRewardId = id, error = null) }

    /** Confirm button — top up, earn, or redeem, per [TopUpUi.mode]. */
    fun submit() {
        when (_ui.value.mode) {
            TagMode.ADD_CREDIT -> addCredit()
            TagMode.EARN       -> earnPoints()
            TagMode.REDEEM     -> redeemReward()
        }
    }

    private fun addCredit() {
        val state = _ui.value
        val tagUid = state.tagUid ?: return
        if (state.amountCents <= 0) {
            _ui.update { it.copy(error = "Choose an amount to add.") }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(processing = true, error = null) }
            sl.accountRepo.topUp(
                tagUid = tagUid,
                amountCents = state.amountCents,
                holderName = state.holderInput,
            ).onSuccess { resp ->
                _ui.update {
                    it.copy(
                        processing = false,
                        newBalanceCents = resp.balance_cents,
                        currentBalanceCents = resp.balance_cents,
                        lastAddedCents = resp.amount_cents,
                        holderInput = resp.holder_name ?: it.holderInput,
                        found = true,
                    )
                }
            }.onFailure { t ->
                _ui.update { it.copy(processing = false, error = "Top-up failed: ${t.message}") }
            }
        }
    }

    /** Award the selected activity's points to the tag. */
    private fun earnPoints() {
        val state = _ui.value
        val tagUid = state.tagUid ?: return
        val activityId = state.selectedActivityId
        if (activityId == null) {
            _ui.update { it.copy(error = "Pick an activity to award.") }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(processing = true, error = null) }
            sl.accountRepo.earn(tagUid, activityId)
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

    /** Redeem the selected reward against the tag's points. */
    private fun redeemReward() {
        val state = _ui.value
        val tagUid = state.tagUid ?: return
        val rewardId = state.selectedRewardId
        if (rewardId == null) {
            _ui.update { it.copy(error = "Pick a reward to redeem.") }
            return
        }
        viewModelScope.launch {
            _ui.update { it.copy(processing = true, error = null) }
            sl.accountRepo.redeem(tagUid, rewardId)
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

    /** Manager/admin: void a charge in the activity list — refunds the tag, then reload. */
    fun voidEntry(ledgerId: Int) {
        val tagUid = _ui.value.tagUid ?: return
        viewModelScope.launch {
            _ui.update { it.copy(looking = true, error = null) }
            sl.accountRepo.voidCharge(tagUid, ledgerId)
                .onSuccess { reload(tagUid) }
                .onFailure { t -> _ui.update { it.copy(looking = false, error = "Void failed: ${t.message}") } }
        }
    }

    // ---- "Assign to Customer" picker (unassigned tag → link an existing customer) ----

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

    /** Link the tapped tag to an existing customer. */
    fun assignCustomer(customerId: Int) {
        val tagUid = _ui.value.tagUid ?: return
        viewModelScope.launch {
            _ui.update { it.copy(processing = true, error = null) }
            sl.accountRepo.assignCustomer(tagUid, customerId)
                .onSuccess { resp ->
                    if (resp.ok) {
                        _ui.update { it.copy(processing = false, pickerOpen = false) }
                        reload(tagUid)   // pull the freshly-bound profile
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

    /** Dismiss the success panel and return to this tag's profile view, refreshed. */
    fun continueOnProfile() {
        val tagUid = _ui.value.tagUid ?: return
        _ui.update {
            it.copy(
                newBalanceCents = null, newPointsBalance = null,
                lastAddedCents = 0, lastPointsDelta = 0, lastPointsLabel = "",
                selectedActivityId = null, selectedRewardId = null,
                error = null,
            )
        }
        reload(tagUid)   // pull the updated balance / points / activity
    }

    /** Clear everything to top up a different tag (keep the loyalty catalogs). */
    fun reset() = _ui.update { TopUpUi(activities = it.activities, rewards = it.rewards) }

    class Factory(private val ctx: Context, private val sl: ServiceLocator) :
        ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            TopUpVm(ctx.applicationContext, sl) as T
    }
}
