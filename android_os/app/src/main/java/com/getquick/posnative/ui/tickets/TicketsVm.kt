package com.getquick.posnative.ui.tickets

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.getquick.posnative.ServiceLocator
import com.getquick.posnative.db.TicketEntity
import com.getquick.posnative.ui.pos.TicketResumeBridge
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class TicketsUi(
    val tickets: List<TicketEntity> = emptyList(),
)

class TicketsVm(
    private val ctx: Context,
    private val sl: ServiceLocator,
) : ViewModel() {

    private val _ui = MutableStateFlow(TicketsUi())
    val ui = _ui.asStateFlow()

    init {
        viewModelScope.launch {
            sl.ticketRepo.observeOpen().collect { tickets ->
                _ui.update { it.copy(tickets = tickets) }
            }
        }
    }

    fun resume(id: String, after: () -> Unit) {
        // PosVm reads this on its next init() — navigation back to POS will hydrate the cart
        TicketResumeBridge.setPending(id)
        after()
    }

    fun void(id: String) {
        viewModelScope.launch { sl.ticketRepo.void(id) }
    }

    fun delete(id: String) {
        viewModelScope.launch { sl.ticketRepo.delete(id) }
    }

    class Factory(private val ctx: Context, private val sl: ServiceLocator) :
        ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            TicketsVm(ctx.applicationContext, sl) as T
    }
}
