package com.commerce.order.checkout.presentation

import com.commerce.order.CouponSimulator
import com.commerce.order.FaultyCouponClient.Mode
import com.commerce.order.FaultyCouponClient.Operation
import com.commerce.order.OrderIntegrationTest
import com.commerce.support.Http
import com.commerce.support.HttpResult
import com.commerce.support.TestClock
import com.commerce.support.concurrently
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.dao.DuplicateKeyException
import java.time.Duration

class CheckoutOrderApiTest : OrderIntegrationTest() {
    private fun cartAdd(user: Http, skuId: Long, quantity: Int) {
        user.post("/api/v1/cart/items/$skuId", mapOf("quantity" to quantity)).status shouldBe 200
    }

    private fun checkoutOf(user: Http, vararg skuIds: Long): HttpResult {
        val response = user.post("/api/v1/checkouts", mapOf("skuIds" to skuIds.toList()))
        response.status shouldBe 201
        return response
    }

    private fun idOf(response: HttpResult, field: String): Long {
        return (response.map[field] as Number).toLong()
    }

    private fun placeOrder(user: Http, checkoutId: Long, expectedAmount: Long): HttpResult {
        return user.post("/api/v1/checkouts/$checkoutId/orders", mapOf("expectedAmount" to expectedAmount))
    }

    private fun orderCount(): Int {
        return orderDatabase.sql("SELECT COUNT(*) FROM orders").query(Int::class.java).single()
    }

    private fun attemptCount(): Int {
        return orderDatabase.sql("SELECT COUNT(*) FROM payment_attempts").query(Int::class.java).single()
    }

    private fun confirm(user: Http, orderId: Long, placed: HttpResult): HttpResult {
        val attemptId = placed.map["attemptId"] as String
        val amount = idOf(placed, "amount")
        return user.post(
            "/api/v1/orders/$orderId/payments/confirm",
            mapOf(
                "paymentKey" to fakeTossPayments.authenticate(orderId = attemptId, amount = amount),
                "paymentAttemptId" to attemptId,
                "amount" to amount,
            ),
        )
    }

    @Test
    fun `주문서에서 쿠폰을 골라 결제하기를 하면 주문을 만들고 재고를 차감하고 쿠폰을 잡아 결제를 준비한다`() {
        val sku = skuOf(product(10_000))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 2)
        val coupon = issued(template(value = 3_000), 1)
        val checkoutId = idOf(checkoutOf(user, sku), "checkoutId")
        user.put("/api/v1/checkouts/$checkoutId/coupon", mapOf("userCouponId" to coupon)).status shouldBe 200

        val placed = placeOrder(user, checkoutId, expectedAmount = 17_000)

        placed.status shouldBe 200
        placed.map["code"] shouldBe "READY"
        idOf(placed, "amount") shouldBe 17_000
        val orderId = idOf(placed, "orderId")
        val order = user.get("/api/v1/orders/$orderId")
        order.map["status"] shouldBe "PENDING"
        idOf(order, "totalAmount") shouldBe 20_000
        skuStock(sku) shouldBe 98
        couponStatus(coupon) shouldBe "RESERVED"
        val sheet = user.get("/api/v1/checkouts/$checkoutId")
        sheet.map["status"] shouldBe "ORDERED"
        idOf(sheet, "orderId") shouldBe orderId

        confirm(user, orderId, placed).status shouldBe 200
        relayAll()
        orderStatus(orderId) shouldBe "PAID"
        couponStatus(coupon) shouldBe "USED"
        (user.get("/api/v1/cart").body as List<*>).size shouldBe 0
    }

    @Test
    fun `같은 요청을 다시 보내도 새 주문 없이 같은 orderId와 attemptId와 amount를 돌려준다`() {
        val sku = skuOf(product(10_000))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 1)
        val coupon = issued(template(value = 3_000), 1)
        val checkoutId = idOf(checkoutOf(user, sku), "checkoutId")
        user.put("/api/v1/checkouts/$checkoutId/coupon", mapOf("userCouponId" to coupon)).status shouldBe 200

        val first = placeOrder(user, checkoutId, expectedAmount = 7_000)
        val second = placeOrder(user, checkoutId, expectedAmount = 7_000)

        second.status shouldBe 200
        second.body shouldBe first.body
        orderCount() shouldBe 1
        attemptCount() shouldBe 1
        skuStock(sku) shouldBe 99
        couponStatus(coupon) shouldBe "RESERVED"
    }

    @Test
    fun `같은 주문서로 동시에 결제하기를 눌러도 주문은 하나이고 다시 보내면 같은 결과다`() {
        val sku = skuOf(product(10_000))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 1)
        val checkoutId = idOf(checkoutOf(user, sku), "checkoutId")

        val responses = concurrently(4) { placeOrder(user, checkoutId, expectedAmount = 10_000) }

        responses.map { response -> response.status }.toSet().all { status -> status == 200 || status == 409 } shouldBe
            true
        (responses.count { response -> response.status == 200 } >= 1) shouldBe true
        orderCount() shouldBe 1
        skuStock(sku) shouldBe 99
        val retried = placeOrder(user, checkoutId, expectedAmount = 10_000)
        retried.status shouldBe 200
        attemptCount() shouldBe 1
    }

    @Test
    fun `결제 금액이 주문서와 다르면 409 CHECKOUT_AMOUNT_MISMATCH이고 재고도 주문도 그대로다`() {
        val sku = skuOf(product(10_000))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 1)
        val coupon = issued(template(value = 3_000), 1)
        val checkoutId = idOf(checkoutOf(user, sku), "checkoutId")
        user.put("/api/v1/checkouts/$checkoutId/coupon", mapOf("userCouponId" to coupon)).status shouldBe 200

        val stale = placeOrder(user, checkoutId, expectedAmount = 10_000)

        stale.status shouldBe 409
        stale.map["code"] shouldBe "CHECKOUT_AMOUNT_MISMATCH"
        orderCount() shouldBe 0
        skuStock(sku) shouldBe 100
        couponStatus(coupon) shouldBe "ISSUED"
        placeOrder(user, checkoutId, expectedAmount = 7_000).status shouldBe 200
    }

    @Test
    fun `주문서를 만든 뒤 가격이 바뀌면 409 CHECKOUT_PRICE_CHANGED이고 새 주문서로는 새 가격에 주문한다`() {
        val productId = product(10_000)
        val sku = skuOf(productId)
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 1)
        val checkoutId = idOf(checkoutOf(user, sku), "checkoutId")
        changePrice(productId, 12_000)

        val rejected = placeOrder(user, checkoutId, expectedAmount = 10_000)

        rejected.status shouldBe 409
        rejected.map["code"] shouldBe "CHECKOUT_PRICE_CHANGED"
        orderCount() shouldBe 0
        skuStock(sku) shouldBe 100
        user.get("/api/v1/checkouts/$checkoutId").map["priceChanged"] shouldBe true
        val fresh = checkoutOf(user, sku)
        idOf(fresh, "payAmount") shouldBe 12_000
        placeOrder(user, idOf(fresh, "checkoutId"), expectedAmount = 12_000).status shouldBe 200
    }

    @Test
    fun `만료된 주문서는 409 CHECKOUT_EXPIRED이고 주문하지 않는다`() {
        val sku = skuOf(product(10_000))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 1)
        val checkoutId = idOf(checkoutOf(user, sku), "checkoutId")
        TestClock.advance(Duration.ofMinutes(30))

        val response = placeOrder(user, checkoutId, expectedAmount = 10_000)

        response.status shouldBe 409
        response.map["code"] shouldBe "CHECKOUT_EXPIRED"
        orderCount() shouldBe 0
    }

    @Test
    fun `주문서를 만든 뒤 재고가 바닥나면 409 OUT_OF_STOCK이고 주문서는 열려 있어 재고가 돌아오면 다시 할 수 있다`() {
        val sku = skuOf(product(10_000, stock = 5))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 2)
        val checkoutId = idOf(checkoutOf(user, sku), "checkoutId")
        orderDatabase.sql("UPDATE skus SET stock = 1 WHERE id = ?").param(sku).update()

        val rejected = placeOrder(user, checkoutId, expectedAmount = 20_000)

        rejected.status shouldBe 409
        rejected.map["code"] shouldBe "OUT_OF_STOCK"
        user.get("/api/v1/checkouts/$checkoutId").map["status"] shouldBe "OPEN"
        orderDatabase.sql("UPDATE skus SET stock = 5 WHERE id = ?").param(sku).update()
        placeOrder(user, checkoutId, expectedAmount = 20_000).status shouldBe 200
    }

    @Test
    fun `주문서 쿠폰을 PG 준비 전에 쿠폰 서비스가 거절하면 주문은 남고 본문의 orderId로 쿠폰 없이 준비를 다시 할 수 있다`() {
        val sku = skuOf(product(10_000))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 1)
        val coupon = issued(template(value = 3_000), 1)
        val checkoutId = idOf(checkoutOf(user, sku), "checkoutId")
        user.put("/api/v1/checkouts/$checkoutId/coupon", mapOf("userCouponId" to coupon)).status shouldBe 200
        CouponSimulator.expire(coupon)

        val refused = placeOrder(user, checkoutId, expectedAmount = 7_000)

        refused.status shouldBe 422
        refused.map["code"] shouldBe "COUPON_EXPIRED"
        val orderId = idOf(refused, "orderId")
        orderStatus(orderId) shouldBe "PENDING"
        orderCount() shouldBe 1
        val again = placeOrder(user, checkoutId, expectedAmount = 7_000)
        again.status shouldBe 422
        idOf(again, "orderId") shouldBe orderId
        orderCount() shouldBe 1
        val retried = user.post("/api/v1/orders/$orderId/payments/prepare", mapOf("userCouponId" to null))
        retried.status shouldBe 200
        idOf(retried, "amount") shouldBe 10_000
    }

    @Test
    fun `쿠폰을 고른 결제하기에서 쿠폰 서비스가 죽어 있으면 503 COUPON_UNAVAILABLE이지만 주문은 남고 다시 하면 같은 주문으로 이어진다`() {
        val sku = skuOf(product(10_000))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 1)
        val coupon = issued(template(value = 3_000), 1)
        val checkoutId = idOf(checkoutOf(user, sku), "checkoutId")
        user.put("/api/v1/checkouts/$checkoutId/coupon", mapOf("userCouponId" to coupon)).status shouldBe 200
        faultyCouponClient.fail(operation = Operation.RESERVE, mode = Mode.FAIL_BEFORE)

        val unavailable = placeOrder(user, checkoutId, expectedAmount = 7_000)

        unavailable.status shouldBe 503
        unavailable.map["code"] shouldBe "COUPON_UNAVAILABLE"
        val orderId = idOf(unavailable, "orderId")
        relayAll()
        eventually(10_000) {
            val retried = placeOrder(user, checkoutId, expectedAmount = 7_000)
            retried.status shouldBe 200
            idOf(retried, "orderId") shouldBe orderId
            idOf(retried, "amount") shouldBe 7_000
        }
        orderCount() shouldBe 1
    }

    @Test
    fun `새 주문서로 결제하기를 하면 결제 대기 중이던 이전 주문을 대체해 재고를 돌려준다`() {
        val first = skuOf(product(10_000))
        val second = skuOf(product(20_000))
        val user = orderApi.asUser(1)
        cartAdd(user, first, 1)
        cartAdd(user, second, 1)
        val firstPlaced = placeOrder(user, idOf(checkoutOf(user, first), "checkoutId"), expectedAmount = 10_000)
        val secondPlaced = placeOrder(user, idOf(checkoutOf(user, second), "checkoutId"), expectedAmount = 20_000)

        orderStatus(idOf(firstPlaced, "orderId")) shouldBe "EXPIRED"
        orderStatus(idOf(secondPlaced, "orderId")) shouldBe "PENDING"
        skuStock(first) shouldBe 100
        skuStock(second) shouldBe 99
    }

    @Test
    fun `주문한 주문서는 쿠폰을 바꿀 수 없고 같은 장바구니의 다른 주문서는 다른 주문이 된다`() {
        val sku = skuOf(product(10_000))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 1)
        val coupon = issued(template(), 1)
        val ordered = idOf(checkoutOf(user, sku), "checkoutId")
        val other = idOf(checkoutOf(user, sku), "checkoutId")
        val firstOrderId = idOf(placeOrder(user, ordered, expectedAmount = 10_000), "orderId")

        val change = user.put("/api/v1/checkouts/$ordered/coupon", mapOf("userCouponId" to coupon))
        val secondOrderId = idOf(placeOrder(user, other, expectedAmount = 10_000), "orderId")

        change.status shouldBe 409
        change.map["code"] shouldBe "CHECKOUT_ALREADY_ORDERED"
        (firstOrderId == secondOrderId) shouldBe false
        orderStatus(firstOrderId) shouldBe "EXPIRED"
    }

    @Test
    fun `남의 주문서와 없는 주문서는 404, 토큰이 없으면 401, 금액이 없거나 0이면 400이다`() {
        val sku = skuOf(product(10_000))
        cartAdd(orderApi.asUser(1), sku, 1)
        val checkoutId = idOf(checkoutOf(orderApi.asUser(1), sku), "checkoutId")

        val others = placeOrder(orderApi.asUser(2), checkoutId, expectedAmount = 10_000)
        val missing = placeOrder(orderApi.asUser(1), 999_999, expectedAmount = 10_000)

        listOf(others, missing).forEach { response ->
            response.status shouldBe 404
            response.map["code"] shouldBe "CHECKOUT_NOT_FOUND"
        }
        orderApi.post("/api/v1/checkouts/$checkoutId/orders", mapOf("expectedAmount" to 10_000)).status shouldBe 401
        orderApi.asUser(1).post("/api/v1/checkouts/$checkoutId/orders", mapOf<String, Any?>()).status shouldBe 400
        placeOrder(orderApi.asUser(1), checkoutId, expectedAmount = 0).status shouldBe 400
        orderCount() shouldBe 0
    }

    @Test
    fun `orders의 checkout_id는 유일 키라서 같은 주문서로 주문 행을 하나 더 넣을 수 없다`() {
        val sku = skuOf(product(10_000))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 1)
        val checkoutId = idOf(checkoutOf(user, sku), "checkoutId")
        placeOrder(user, checkoutId, expectedAmount = 10_000).status shouldBe 200

        val duplicate = runCatching {
            orderDatabase
                .sql(
                    """
                    INSERT INTO orders (
                        user_id, checkout_id, status, total_amount, pay_deadline, created_at, item_count, representative_name
                    ) VALUES (1, ?, 'PENDING', 1000, '2099-01-01 00:00:00', '2026-11-01 00:00:00', 1, '중복')
                    """.trimIndent(),
                ).param(checkoutId)
                .update()
        }.exceptionOrNull()

        (duplicate is DuplicateKeyException) shouldBe true
    }
}
