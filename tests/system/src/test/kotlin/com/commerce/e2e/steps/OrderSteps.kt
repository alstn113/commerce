package com.commerce.e2e.steps

import com.commerce.support.HttpResult
import io.kotest.matchers.shouldBe
import java.util.UUID

class OrderSteps {
    fun checkout(account: Account, vararg products: Product): HttpResult {
        val response = account.api.post(
            path = "/api/v1/checkouts",
            body = mapOf("skuIds" to products.map { product -> product.skuId }),
        )
        response.status shouldBe 201
        return response
    }

    fun selectCoupon(account: Account, checkoutId: Long, couponId: Long?): HttpResult {
        val response = account.api.put(
            path = "/api/v1/checkouts/$checkoutId/coupon",
            body = mapOf("userCouponId" to couponId),
        )
        response.status shouldBe 200
        return response
    }

    fun pay(account: Account, checkoutId: Long, expectedAmount: Long): HttpResult {
        return account.api.post(
            path = "/api/v1/checkouts/$checkoutId/orders",
            body = mapOf("expectedAmount" to expectedAmount),
        )
    }

    fun place(account: Account, couponId: Long?, vararg products: Product): PlacedOrder {
        var sheet = checkout(account, *products)
        val checkoutId = (sheet.map["checkoutId"] as Number).toLong()
        if (couponId != null) {
            sheet = selectCoupon(account = account, checkoutId = checkoutId, couponId = couponId)
        }
        val response = pay(
            account = account,
            checkoutId = checkoutId,
            expectedAmount = (sheet.map["payAmount"] as Number).toLong(),
        )
        response.status shouldBe 200
        return PlacedOrder(
            orderId = (response.map["orderId"] as Number).toLong(),
            preparation = PaymentPreparation(
                attemptId = response.map["attemptId"] as String,
                amount = (response.map["amount"] as Number).toLong(),
            ),
        )
    }

    fun status(account: Account, orderId: Long): String {
        return account.api.get("/api/v1/orders/$orderId").map["status"] as String
    }

    fun couponResult(account: Account, orderId: Long): String? {
        return account.api.get("/api/v1/orders/$orderId").map["couponResult"] as String?
    }

    fun cancel(account: Account, orderId: Long, quantities: Map<Long, Int>? = null): Long {
        val response = account.api
            .withHeader("Idempotency-Key", UUID.randomUUID().toString())
            .post(
                path = "/api/v1/orders/$orderId/cancel",
                body = mapOf("quantities" to quantities),
            )
        response.status shouldBe 200
        return (response.map["refund"] as Number).toLong()
    }

    fun itemIds(account: Account, orderId: Long): List<Long> {
        val items = account.api.get("/api/v1/orders/$orderId").map["items"] as List<*>
        return items.map { item -> ((item as Map<*, *>)["itemId"] as Number).toLong() }
    }
}
