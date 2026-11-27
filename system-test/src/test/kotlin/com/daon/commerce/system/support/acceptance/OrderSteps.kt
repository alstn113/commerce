package com.daon.commerce.system.support.acceptance

import com.daon.commerce.order.ordering.application.dto.OrderQuery
import com.daon.commerce.order.ordering.application.dto.OrderResult
import com.daon.commerce.system.support.AbstractAcceptanceTest
import io.kotest.matchers.shouldBe

class OrderSteps(private val acceptanceTest: AbstractAcceptanceTest) {
    fun place(userId: Long): Long {
        val response = acceptanceTest.orderApi.asUser(userId).post("/orders")
        response.status shouldBe 200
        return (response.map["orderId"] as Number).toLong()
    }

    fun find(orderId: Long): OrderResult {
        return acceptanceTest.getOrderService(OrderQuery(orderId = orderId))
    }

    fun status(orderId: Long): String {
        return find(orderId).status
    }

    fun cancel(
        orderId: Long,
        userId: Long,
        quantities: Map<Long, Int>? = null,
    ): Long {
        val response = acceptanceTest.orderApi.asUser(userId).post(
            path = "/orders/$orderId/cancel",
            body = mapOf("quantities" to quantities),
        )
        response.status shouldBe 200
        return (response.map["refund"] as Number).toLong()
    }

    fun itemIds(orderId: Long): List<Long> {
        return find(orderId).units.map { unit -> unit.itemId }.distinct()
    }
}
