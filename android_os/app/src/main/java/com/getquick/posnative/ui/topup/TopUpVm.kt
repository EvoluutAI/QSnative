package com.getquick.posnative.ui.topup

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.getquick.posnative.ServiceLocator
import com.getquick.posnative.api.LedgerEntryDto
import com.getquick.posnative.util.dollarsToCents
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TopUpUi(
    val keyfob: String? = null,
    val holderInput: String = "",
    val currentBalanceCents: Int = 0,
    val found: Boolean = false,
    val amount: String = "",
    val looking: Boolean = false,      // balance + activity lookup in flight
    val processing: Boolean = false,   // top-up in flight
    val error: String? = null,
    val newBalanceCents: Int? = null,  // non-null once a top-up succeeds
    val lastAddedCents: Int = 0,
    val entries: List<LedgerEntryDto> = emptyList(),  // activity statement
) {
    val amountCents: Int get() = dollarsToCents(amount)
    val canSubmit: Boolean get() = keyfob != null && amountCents > 0 && !processing && !looking
}

class TopUpVm(
    private val ctx: Context,
    private val sl: ServiceLocator,
) : ViewModel() {

    private val _ui = MutableStateFlow(TopUpUi())
    val ui = _ui.asStateFlow()

    /** A card was tapped. Capture the keyfob and pull its current balance. */
    fun onKeyfobScanned(keyfob: String) {
        if (keyfob.isBlank()) return
        // Ignore a re-read of the same card we're already showing (unless a top-up finished).
        if (keyfob == _ui.value.keyfob && _ui.value.newBalanceCents == null) return
        _ui.update {
            TopUpUi(keyfob = keyfob, looking = true)
        }
        loadCard(keyfob)
    }

    /** Pull balance + activity statement for a keyfob. */
    private fun loadCard(keyfob: String) {
        viewModelScope.launch {
            sl.accountRepo.ledger(keyfob)
                .onSuccess { r ->
                    _ui.update {
                        it.copy(
                            looking = false,
                            found = r.found,
                            currentBalanceCents = r.balance_cents,
                            holderInput = r.holder_name ?: "",
                            entries = r.entries,
                        )
                    }
                }
                .onFailure { t ->
                    _ui.update { it.copy(looking = false, error = "Couldn't read card: ${t.message}") }
                }
        }
    }

    fun setAmount(s: String) = _ui.update {
        it.copy(amount = s.filter { c -> c.isDigit() || c == '.' }, error = null)
    }

    fun applyQuick(cents: Int) = _ui.update {
        it.copy(amount = String.format("%.2f", cents / 100.0), error = null)
    }

    fun setHolder(s: String) = _ui.update { it.copy(holderInput = s) }

    fun submit() {
        val state = _ui.value
        val keyfob = state.keyfob ?: return
        if (state.amountCents <= 0) {
            _ui.update { it.copy(error = "Enter an amount to add.") }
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
                        holderInput = resp.holder_name ?: it.holderInput,
                        found = true,
                    )
                }
            }.onFailure { t ->
                _ui.update { it.copy(processing = false, error = "Top-up failed: ${t.message}") }
            }
        }
    }

    /** Clear everything to top up a different card. */
    fun reset() = _ui.update { TopUpUi() }

    class Factory(private val ctx: Context, private val sl: ServiceLocator) :
        ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            TopUpVm(ctx.applicationContext, sl) as T
    }
}
