package com.commerce.order.cancel.domain.service

import com.commerce.order.ordering.domain.OrderItemUnit

object CancelUnitSelector {
    fun select(active: List<OrderItemUnit>, quantities: Map<Long, Int>?): List<OrderItemUnit>? {
        if (quantities == null) {
            return active
        }
        return quantities.flatMap { (orderItemId, quantity) ->
            val itemUnits = active.filter { unit -> unit.orderItemId == orderItemId }
            if (quantity <= 0 || itemUnits.size < quantity) {
                return null
            }
            itemUnits.takeLast(quantity)
        }
    }
}
