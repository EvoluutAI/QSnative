package com.getquick.posnative.ui.tickets

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.getquick.posnative.ServiceLocator
import com.getquick.posnative.api.OpenTicketDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TicketsUi(
    val tickets: List<OpenTicketDto> = emptyList(),
    val totalOutstandingCents: Int = 0,
    val loading: Boolean = false,
    val error: String? = null,
)

/**
 * Open Tickets = every customer's unpaid, itemized tab, server-side. Backed by
 * GET /accounts/open_tickets (tags with a negative balance), so the list matches
 * the admin dashboard and each tag's Top-up ledger. Settling an open ticket is an
 * Add Credit top-up until the balance clears — done from the tag's ledger view.
 */
class TicketsVm(
    private val ctx: Context,
    private val sl: ServiceLocator,
) : ViewModel() {

    private val _ui = MutableStateFlow(TicketsUi())
    val ui = _ui.asStateFlow()

    init { load() }

    /** Pull the current open tickets (server-side tabs). */
    fun load() {
        viewModelScope.launch {
            _ui.update { it.copy(loading = true, error = null) }
            sl.accountRepo.openTickets()
                .onSuccess { r ->
                    _ui.update {
                        it.copy(loading = false, tickets = r.open_tickets,
                            totalOutstandingCents = r.total_outstanding_cents)
                    }
                }
                .onFailure { t ->
                    _ui.update { it.copy(loading = false, error = "Couldn't load open tickets: ${t.message}") }
                }
        }
    }

    class Factory(private val ctx: Context, private val sl: ServiceLocator) :
        ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            TicketsVm(ctx.applicationContext, sl) as T
    }
}
