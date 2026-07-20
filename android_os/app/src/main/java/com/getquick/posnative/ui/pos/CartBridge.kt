package com.getquick.posnative.ui.pos

/**
 * Process-scoped hand-off of the cart between POS and Checkout. Just the lines — a cart
 * is charged to a tag at checkout (growing that customer's open ticket); there is no
 * local parked-ticket concept anymore.
 */
object CartBridge {
    @Volatile var lines: List<CartLine> = emptyList()

    fun stash(items: List<CartLine>) {
        lines = items
    }

    fun take(): List<CartLine> {
        val l = lines
        lines = emptyList()
        return l
    }

    fun peek(): List<CartLine> = lines
}
