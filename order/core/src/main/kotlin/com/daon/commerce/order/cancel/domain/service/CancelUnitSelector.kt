package com.daon.commerce.order.cancel.domain.service

import com.daon.commerce.order.ordering.domain.OrderUnit

object CancelUnitSelector {
    fun select(
        active: List<OrderUnit>,
        quantities: Map<Long, Int>?,
    ): List<OrderUnit>? {
        if (quantities == null) {
            return active
        }
        return quantities.flatMap { (itemId, quantity) ->
            val itemUnits = active.filter { unit -> unit.itemId == itemId }
            if (quantity <= 0 || itemUnits.size < quantity) {
                return null
            }
            itemUnits.takeLast(quantity)
        }
    }
}
