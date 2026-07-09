package com.getquick.posnative.ui.pos

/**
 * Process-scoped hand-off between POS and Checkout.
 * Also tracks an active ticket id so checkout can close the ticket on completion.
 */
object CartBridge {
    @Volatile var lines: List<CartLine> = emptyList()
    @Volatile var ticketId: String? = null      // null = ad-hoc cart; non-null = resumed from a ticket

    fun stash(items: List<CartLine>, fromTicketId: String? = null) {
        lines = items
        ticketId = fromTicketId
    }

    fun take(): List<CartLine> {
        val l = lines
        lines = emptyList()
        ticketId = null
        return l
    }

    fun peek(): List<CartLine> = lines
    fun peekTicketId(): String? = ticketId
}
