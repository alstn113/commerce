package com.daon.commerce.system.support.acceptance

import com.daon.commerce.order.ordering.application.dto.OrderQuery
import com.daon.commerce.order.ordering.application.dto.OrderResult
import com.daon.commerce.system.support.AbstractAcceptanceTest
import io.kotest.matchers.shouldBe

class 주문Steps(private val acceptanceTest: AbstractAcceptanceTest) {
    fun 주문한다(사용자: Long): Long {
        val response = acceptanceTest.orderApi.asUser(사용자).post("/orders")
        response.status shouldBe 200
        return (response.map["orderId"] as Number).toLong()
    }

    fun 조회한다(주문ID: Long): OrderResult {
        return acceptanceTest.getOrderService(OrderQuery(orderId = 주문ID))
    }

    fun 상태(주문ID: Long): String {
        return 조회한다(주문ID).status
    }

    fun 취소한다(
        주문ID: Long,
        사용자: Long,
        수량: Map<Long, Int>? = null,
    ): Long {
        val response = acceptanceTest.orderApi.asUser(사용자).post(
            path = "/orders/$주문ID/cancel",
            body = mapOf("quantities" to 수량),
        )
        response.status shouldBe 200
        return (response.map["refund"] as Number).toLong()
    }

    fun 품목ID들(주문ID: Long): List<Long> {
        return 조회한다(주문ID).units.map { unit -> unit.itemId }.distinct()
    }
}
