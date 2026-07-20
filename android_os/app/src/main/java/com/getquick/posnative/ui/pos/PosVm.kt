package com.getquick.posnative.ui.pos

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.getquick.posnative.ServiceLocator
import com.getquick.posnative.db.CategoryEntity
import com.getquick.posnative.db.ItemEntity
import com.getquick.posnative.ui.park.ParkResultBridge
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
    /** Count of server-side open tickets (tags running a tab), for the top-bar badge. */
    val openTicketCount: Int = 0,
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
        // The open-ticket badge counts server-side open tickets (tags running a tab), kept
        // fresh by SyncManager's foreground poll. Refresh once now so a tab charged elsewhere
        // (or on the just-finished checkout) shows promptly when POS opens.
        viewModelScope.launch {
            sl.syncManager.openTicketCount.collect { n ->
                _ui.update { it.copy(openTicketCount = n) }
            }
        }
        viewModelScope.launch { sl.syncManager.refreshOpenTicketCount() }
        // A successful Park charges the cart to the customer's tag → clear it from the POS cart.
        // (Parking doesn't clear the cart up front, so cancelling a park leaves it intact.)
        viewModelScope.launch {
            ParkResultBridge.parked.collect { parked ->
                if (parked) { clearCart(); ParkResultBridge.consume() }
            }
        }
        // The menu renders from the local Room cache, so it shows instantly even when
        // the network is slow or this screen is recreated (e.g. after cancelling a
        // checkout). Only pull the catalog from the server when nothing is cached yet;
        // staff refresh on demand with the "Refresh Catalog" button.
        // This gate is just an instant first-paint safety: SyncManager's foreground
        // poll keeps the catalog fresh thereafter (it refreshes whenever the server's
        // catalog version token changes), so no per-screen polling is needed here.
        viewModelScope.launch {
            if (sl.catalogRepo.isEmpty()) refresh()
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

    fun clearCart() = _ui.update { it.copy(cart = emptyList()) }

    fun signOut(after: () -> Unit) {
        viewModelScope.launch {
            sl.authRepo.logout()
            after()
        }
    }

    /** Hand the cart off to checkout via the in-memory bridge. */
    fun stashCartForCheckout() {
        CartBridge.stash(_ui.value.cart)
        _ui.update { it.copy(cart = emptyList()) }
    }

    /** Hand the cart off to the Park flow. Unlike checkout, this does NOT clear the POS cart —
     *  a cancelled park keeps it; a successful park clears it via [ParkResultBridge]. */
    fun stashCartForPark() {
        CartBridge.stash(_ui.value.cart)
    }

    class Factory(private val ctx: Context, private val sl: ServiceLocator) :
        ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            PosVm(ctx.applicationContext, sl) as T
    }
}
