package com.getquick.posnative.ui.pos

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.getquick.posnative.ServiceLocator
import com.getquick.posnative.db.CategoryEntity
import com.getquick.posnative.db.ItemEntity
import com.getquick.posnative.db.TicketEntity
import com.getquick.posnative.db.TicketLineEntity
import com.getquick.posnative.util.isoUtcNow
import com.getquick.posnative.util.newUuid
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CartLine(
    val itemId: Int,
    val name: String,
    val unitPriceCents: Int,
    val qty: Int,
) {
    val lineTotalCents: Int get() = unitPriceCents * qty
}

data class PosUi(
    val items: List<ItemEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val selectedCategoryId: Int? = null,    // null = All
    val search: String = "",
    val cart: List<CartLine> = emptyList(),
    val refreshing: Boolean = false,
    val error: String? = null,
    val cashier: String? = null,
    val openTicketCount: Int = 0,
    /** When non-null, the cart was resumed from this ticket. */
    val activeTicketId: String? = null,
    val activeTicketName: String? = null,
)

class PosVm(
    private val ctx: Context,
    private val sl: ServiceLocator,
) : ViewModel() {

    private val _ui = MutableStateFlow(PosUi())
    val ui = _ui.asStateFlow()

    val cartCount get() = _ui.value.cart.sumOf { it.qty }
    val cartTotalCents get() = _ui.value.cart.sumOf { it.lineTotalCents }

    init {
        viewModelScope.launch {
            sl.catalogRepo.observeItems().combine(sl.catalogRepo.observeCategories()) { i, c ->
                Pair(i, c)
            }.collect { (items, cats) ->
                _ui.update { it.copy(items = items, categories = cats) }
            }
        }
        viewModelScope.launch {
            sl.session.userNameFlow.collect { name ->
                _ui.update { it.copy(cashier = name) }
            }
        }
        viewModelScope.launch {
            sl.ticketRepo.observeOpenCount().collect { n ->
                _ui.update { it.copy(openTicketCount = n) }
            }
        }
        viewModelScope.launch { refresh() }

        // If we just came back from Tickets with a resumed ticket, hydrate the cart
        TicketResumeBridge.consume()?.let { resumed ->
            viewModelScope.launch { hydrateFromTicket(resumed) }
        }
    }

    suspend fun refresh() {
        _ui.update { it.copy(refreshing = true, error = null) }
        sl.catalogRepo.refreshFromServer()
            .onFailure { t ->
                _ui.update { it.copy(error = "Couldn't refresh catalog: ${t.message}") }
            }
        _ui.update { it.copy(refreshing = false) }
    }

    fun setCategory(catId: Int?) = _ui.update { it.copy(selectedCategoryId = catId) }
    fun setSearch(q: String) = _ui.update { it.copy(search = q) }

    fun addToCart(item: ItemEntity) {
        _ui.update { state ->
            val existing = state.cart.firstOrNull { it.itemId == item.id }
            val cart = if (existing != null) {
                state.cart.map { if (it.itemId == item.id) it.copy(qty = it.qty + 1) else it }
            } else {
                state.cart + CartLine(item.id, item.name, item.priceCents, 1)
            }
            state.copy(cart = cart)
        }
    }

    fun changeQty(itemId: Int, delta: Int) {
        _ui.update { state ->
            val cart = state.cart
                .map {
                    if (it.itemId == itemId) it.copy(qty = (it.qty + delta).coerceAtLeast(0))
                    else it
                }
                .filter { it.qty > 0 }
            state.copy(cart = cart)
        }
    }

    fun removeLine(itemId: Int) {
        _ui.update { it.copy(cart = it.cart.filter { l -> l.itemId != itemId }) }
    }

    fun clearCart() = _ui.update {
        it.copy(cart = emptyList(), activeTicketId = null, activeTicketName = null)
    }

    fun signOut(after: () -> Unit) {
        viewModelScope.launch {
            sl.authRepo.logout()
            after()
        }
    }

    /** Save cart as a ticket. If we came from a ticket, overwrite it; else create a new one. */
    fun parkAsTicket(name: String, onSaved: () -> Unit) {
        viewModelScope.launch {
            val state = _ui.value
            if (state.cart.isEmpty()) return@launch

            val now = isoUtcNow()
            val userId = sl.session.userId()
            val ticketId = state.activeTicketId ?: newUuid()
            val subtotal = state.cart.sumOf { it.lineTotalCents }

            val ticket = TicketEntity(
                id = ticketId,
                name = name.ifBlank { "Untitled" },
                userId = userId,
                status = "open",
                subtotalCents = subtotal,
                totalCents = subtotal,
                createdAt = state.activeTicketId?.let {
                    sl.ticketRepo.ticket(it)?.createdAt
                } ?: now,
                updatedAt = now,
            )
            val lines = state.cart.map { l ->
                TicketLineEntity(
                    id = newUuid(),
                    ticketId = ticketId,
                    itemId = l.itemId,
                    nameSnapshot = l.name,
                    qty = l.qty,
                    unitPriceCents = l.unitPriceCents,
                    lineTotalCents = l.lineTotalCents,
                )
            }
            sl.ticketRepo.saveTicket(ticket, lines)

            _ui.update {
                it.copy(cart = emptyList(), activeTicketId = null, activeTicketName = null)
            }
            onSaved()
        }
    }

    /** When user tapped a ticket in the Tickets screen, hydrate the POS cart. */
    private suspend fun hydrateFromTicket(ticketId: String) {
        val t = sl.ticketRepo.ticket(ticketId) ?: return
        val ls = sl.ticketRepo.lines(ticketId)
        _ui.update {
            it.copy(
                cart = ls.map { l ->
                    CartLine(
                        itemId = l.itemId ?: -1,
                        name = l.nameSnapshot,
                        unitPriceCents = l.unitPriceCents,
                        qty = l.qty,
                    )
                },
                activeTicketId = t.id,
                activeTicketName = t.name,
            )
        }
    }

    /** Hand the cart off to checkout via the in-memory bridge. */
    fun stashCartForCheckout() {
        CartBridge.stash(_ui.value.cart, fromTicketId = _ui.value.activeTicketId)
        _ui.update { it.copy(cart = emptyList(), activeTicketId = null, activeTicketName = null) }
    }

    class Factory(private val ctx: Context, private val sl: ServiceLocator) :
        ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            PosVm(ctx.applicationContext, sl) as T
    }
}

/** Hand-off when user taps "Resume" on a ticket — read once by PosVm.init. */
object TicketResumeBridge {
    @Volatile private var pending: String? = null
    fun setPending(id: String) { pending = id }
    fun consume(): String? { val v = pending; pending = null; return v }
}
