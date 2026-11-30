package com.commerce.e2e

import com.commerce.support.Http
import io.kotest.matchers.shouldBe

class FakePg(private val order: Http) {
    fun authenticate(attemptId: String, amount: Long): String {
        val response = order.post("/dev/toss/authenticate", mapOf("orderId" to attemptId, "amount" to amount))
        response.status shouldBe 200
        return response.map["paymentKey"] as String
    }

    fun inject(fault: String) {
        order.post("/dev/toss/faults", mapOf("fault" to fault)).status shouldBe 200
    }

    fun pendingFaults(): Int {
        return (order.get("/dev/toss/faults").map["pending"] as Number).toInt()
    }

    fun canceledAmount(attemptId: String): Long {
        return (order.get("/dev/toss/payments/$attemptId").map["canceledAmount"] as Number).toLong()
    }
}
