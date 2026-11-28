package com.daon.commerce.order.cart.domain

object CartLimits {
    const val MAX_LINES = 50
    const val MAX_QUANTITY_PER_LINE = 100
    const val MAX_TOTAL_QUANTITY = 300

    fun isWithin(quantities: Collection<Int>): Boolean {
        return quantities.size <= MAX_LINES &&
            quantities.all { quantity -> quantity <= MAX_QUANTITY_PER_LINE } &&
            quantities.sum() <= MAX_TOTAL_QUANTITY
    }
}
