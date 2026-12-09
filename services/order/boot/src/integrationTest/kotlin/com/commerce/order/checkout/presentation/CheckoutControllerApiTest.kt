package com.commerce.order.checkout.presentation

import com.commerce.order.FaultyCouponClient.Mode
import com.commerce.order.FaultyCouponClient.Operation
import com.commerce.order.OrderIntegrationTest
import com.commerce.order.outbox.infra.coupon.CouponAdapter
import com.commerce.order.product.application.dto.ChangeSkuCommand
import com.commerce.order.product.domain.SkuStatus
import com.commerce.support.Http
import com.commerce.support.HttpResult
import com.commerce.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class CheckoutControllerApiTest : OrderIntegrationTest() {
    private fun cartAdd(user: Http, skuId: Long, quantity: Int) {
        user.post("/api/v1/cart/items/$skuId", mapOf("quantity" to quantity)).status shouldBe 200
    }

    private fun createCheckout(user: Http, vararg skuIds: Long): HttpResult {
        return user.post("/api/v1/checkouts", mapOf("skuIds" to skuIds.toList()))
    }

    private fun checkoutIdOf(response: HttpResult): Long {
        response.status shouldBe 201
        return (response.map["checkoutId"] as Number).toLong()
    }

    private fun amount(response: HttpResult, field: String): Long {
        return (response.map[field] as Number).toLong()
    }

    private fun <T> whileDiscountCallsAreFull(block: () -> T): T {
        val bulkhead = bulkheadRegistry.bulkhead(CouponAdapter.DISCOUNT_BULKHEAD)
        val permits = bulkhead.metrics.availableConcurrentCalls
        repeat(permits) { check(bulkhead.tryAcquirePermission()) }
        try {
            return block()
        } finally {
            repeat(permits) { bulkhead.releasePermission() }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun couponsOf(response: HttpResult): List<Map<String, Any?>> {
        return response.map["coupons"] as List<Map<String, Any?>>
    }

    @Suppress("UNCHECKED_CAST")
    private fun itemsOf(response: HttpResult): List<Map<String, Any?>> {
        return response.map["items"] as List<Map<String, Any?>>
    }

    @Test
    fun `주문서는 고른 줄의 품목·단가·수량을 얼리고 재고도 쿠폰도 장바구니도 건드리지 않는다`() {
        val red = skuOf(product(10_000, name = "빨간 펜"))
        val blue = skuOf(product(20_000))
        val user = orderApi.asUser(1)
        cartAdd(user, red, 2)
        cartAdd(user, blue, 1)
        val fixed = issued(template(value = 3_000, min = 10_000), 1)
        issued(template(type = "RATE", value = 10, maxDiscount = 1_500), 1)

        val response = createCheckout(user, red, red)

        response.status shouldBe 201
        response.map["status"] shouldBe "OPEN"
        response.map["orderId"] shouldBe null
        Instant.parse(response.map["expiresAt"] as String) shouldBe TestClock.instant().plus(Duration.ofMinutes(30))
        itemsOf(response).map { item -> (item["skuId"] as Number).toLong() to item["quantity"] } shouldBe
            listOf(red to 2)
        itemsOf(response).single()["name"] shouldBe "빨간 펜"
        itemsOf(response).single()["unitPrice"] shouldBe 10_000
        itemsOf(response).single()["lineAmount"] shouldBe 20_000
        amount(response, "totalAmount") shouldBe 20_000
        couponsOf(response).map { coupon -> coupon["discountAmount"] to coupon["payAmount"] } shouldBe
            listOf(3_000 to 17_000, 1_500 to 18_500)
        (couponsOf(response).first()["userCouponId"] as Number).toLong() shouldBe fixed
        response.map["couponsAvailable"] shouldBe true
        response.map["selectedUserCouponId"] shouldBe null
        amount(response, "discountAmount") shouldBe 0
        amount(response, "payAmount") shouldBe 20_000
        response.map["priceChanged"] shouldBe false
        response.map["purchasable"] shouldBe true
        skuStock(red) shouldBe 100
        couponStatus(fixed) shouldBe "ISSUED"
        user.get("/api/v1/orders").map["items"] shouldBe emptyList<Any>()
        (user.get("/api/v1/cart").body as List<*>).size shouldBe 2
    }

    @Test
    fun `쿠폰 서비스를 쓸 수 없으면 쿠폰 없이 주문서를 주고 couponsAvailable이 false다`() {
        val sku = skuOf(product(10_000))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 1)
        issued(template(), 1)
        faultyCouponClient.fail(operation = Operation.DISCOUNTS, mode = Mode.FAIL_BEFORE)

        val response = createCheckout(user, sku)

        response.status shouldBe 201
        response.map["couponsAvailable"] shouldBe false
        couponsOf(response) shouldBe emptyList<Any>()
        amount(response, "payAmount") shouldBe 10_000
    }

    @Test
    fun `할인 계산 동시 호출이 상한에 차 있으면 만들기와 조회는 쿠폰 없는 주문서를 주고 자리가 나면 되돌아온다`() {
        val sku = skuOf(product(10_000))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 1)
        issued(template(), 1)
        val checkoutId = checkoutIdOf(createCheckout(user, sku))

        val created = whileDiscountCallsAreFull { createCheckout(user, sku) }
        val viewed = whileDiscountCallsAreFull { user.get("/api/v1/checkouts/$checkoutId") }

        created.status shouldBe 201
        created.map["couponsAvailable"] shouldBe false
        couponsOf(created) shouldBe emptyList<Any>()
        amount(created, "payAmount") shouldBe 10_000
        viewed.status shouldBe 200
        viewed.map["couponsAvailable"] shouldBe false
        couponsOf(viewed) shouldBe emptyList<Any>()
        val recovered = user.get("/api/v1/checkouts/$checkoutId")
        recovered.map["couponsAvailable"] shouldBe true
        couponsOf(recovered).size shouldBe 1
    }

    @Test
    fun `할인 계산 동시 호출이 상한에 차 있을 때 쿠폰을 고르면 503 COUPON_UNAVAILABLE이고 자리가 나면 고를 수 있다`() {
        val sku = skuOf(product(10_000))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 1)
        val coupon = issued(template(), 1)
        val checkoutId = checkoutIdOf(createCheckout(user, sku))

        val full = whileDiscountCallsAreFull {
            user.put("/api/v1/checkouts/$checkoutId/coupon", mapOf("userCouponId" to coupon))
        }

        full.status shouldBe 503
        full.map["code"] shouldBe "COUPON_UNAVAILABLE"
        val selected = user.put("/api/v1/checkouts/$checkoutId/coupon", mapOf("userCouponId" to coupon))
        selected.status shouldBe 200
        amount(selected, "payAmount") shouldBe 7_000
    }

    @Test
    fun `고른 줄이 없거나 본문이 틀리면 400이다`() {
        val sku = skuOf(product(10_000))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 1)

        val empty = user.post("/api/v1/checkouts", mapOf("skuIds" to emptyList<Long>()))

        empty.status shouldBe 400
        empty.map["code"] shouldBe "CART_EMPTY"
        user.post("/api/v1/checkouts", mapOf<String, Any?>()).status shouldBe 400
        user.post("/api/v1/checkouts", mapOf("skuIds" to null)).status shouldBe 400
        user.post("/api/v1/checkouts").status shouldBe 400
    }

    @Test
    fun `내 장바구니에 없는 SKU가 섞이면 400 SELECTED_ITEM_NOT_IN_CART이고 남의 장바구니 SKU도 같다`() {
        val mine = skuOf(product(10_000))
        val others = skuOf(product(20_000))
        cartAdd(orderApi.asUser(1), mine, 1)
        cartAdd(orderApi.asUser(2), others, 1)

        val response = createCheckout(orderApi.asUser(1), mine, others)

        response.status shouldBe 400
        response.map["code"] shouldBe "SELECTED_ITEM_NOT_IN_CART"
    }

    @Test
    fun `판매가 멈춘 줄은 409 SKU_UNAVAILABLE이고 재고가 모자란 줄은 주문서에 담기되 purchasable이 false다`() {
        val suspendedProductId = product(1_000)
        val suspendedSku = skuOf(suspendedProductId)
        val scarce = skuOf(product(2_000, availableQuantity = 1))
        val user = orderApi.asUser(1)
        cartAdd(user, suspendedSku, 1)
        cartAdd(user, scarce, 1)
        changeSkuService(
            ChangeSkuCommand(productId = suspendedProductId, skuId = suspendedSku, status = SkuStatus.SUSPENDED),
        )
        orderDatabase.sql("UPDATE skus SET available_quantity = 0 WHERE id = ?").param(scarce).update()

        val rejected = createCheckout(user, suspendedSku)
        val scarceSheet = createCheckout(user, scarce)

        rejected.status shouldBe 409
        rejected.map["code"] shouldBe "SKU_UNAVAILABLE"
        scarceSheet.status shouldBe 201
        scarceSheet.map["purchasable"] shouldBe false
    }

    @Test
    fun `쿠폰을 고르면 할인액과 결제 금액을 다시 계산해 저장하고 쿠폰은 잡지 않는다`() {
        val sku = skuOf(product(10_000))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 2)
        val coupon = issued(template(value = 3_000), 1)
        val checkoutId = checkoutIdOf(createCheckout(user, sku))

        val selected = user.put("/api/v1/checkouts/$checkoutId/coupon", mapOf("userCouponId" to coupon))

        selected.status shouldBe 200
        (selected.map["selectedUserCouponId"] as Number).toLong() shouldBe coupon
        amount(selected, "discountAmount") shouldBe 3_000
        amount(selected, "payAmount") shouldBe 17_000
        amount(selected, "totalAmount") shouldBe 20_000
        couponStatus(coupon) shouldBe "ISSUED"
        val reread = user.get("/api/v1/checkouts/$checkoutId")
        amount(reread, "payAmount") shouldBe 17_000
        (reread.map["selectedUserCouponId"] as Number).toLong() shouldBe coupon
    }

    @Test
    fun `쿠폰을 null로 바꾸면 쿠폰 서비스가 죽어 있어도 할인이 0으로 돌아간다`() {
        val sku = skuOf(product(10_000))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 1)
        val coupon = issued(template(), 1)
        val checkoutId = checkoutIdOf(createCheckout(user, sku))
        user.put("/api/v1/checkouts/$checkoutId/coupon", mapOf("userCouponId" to coupon)).status shouldBe 200
        faultyCouponClient.fail(operation = Operation.DISCOUNTS, mode = Mode.FAIL_BEFORE)

        val cleared = user.put("/api/v1/checkouts/$checkoutId/coupon", mapOf("userCouponId" to null))

        cleared.status shouldBe 200
        cleared.map["selectedUserCouponId"] shouldBe null
        cleared.map["couponsAvailable"] shouldBe false
        amount(cleared, "payAmount") shouldBe 10_000
    }

    @Test
    fun `쓸 수 없는 쿠폰은 422 COUPON_NOT_APPLICABLE이고 선택은 그대로다`() {
        val sku = skuOf(product(10_000))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 1)
        val usable = issued(template(value = 2_000), 1)
        val tooHighMinimum = issued(template(min = 50_000), 1)
        val others = issued(template(), 2)
        val checkoutId = checkoutIdOf(createCheckout(user, sku))
        user.put("/api/v1/checkouts/$checkoutId/coupon", mapOf("userCouponId" to usable)).status shouldBe 200

        listOf(tooHighMinimum, others, 999L).forEach { userCouponId ->
            val response = user.put("/api/v1/checkouts/$checkoutId/coupon", mapOf("userCouponId" to userCouponId))

            response.status shouldBe 422
            response.map["code"] shouldBe "COUPON_NOT_APPLICABLE"
        }
        amount(user.get("/api/v1/checkouts/$checkoutId"), "payAmount") shouldBe 8_000
    }

    @Test
    fun `쿠폰 서비스를 쓸 수 없을 때 쿠폰을 고르면 503 COUPON_UNAVAILABLE이다`() {
        val sku = skuOf(product(10_000))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 1)
        val coupon = issued(template(), 1)
        val checkoutId = checkoutIdOf(createCheckout(user, sku))
        faultyCouponClient.fail(operation = Operation.DISCOUNTS, mode = Mode.FAIL_BEFORE)

        val response = user.put("/api/v1/checkouts/$checkoutId/coupon", mapOf("userCouponId" to coupon))

        response.status shouldBe 503
        response.map["code"] shouldBe "COUPON_UNAVAILABLE"
        user.put("/api/v1/checkouts/$checkoutId/coupon", mapOf("userCouponId" to 0)).status shouldBe 400
    }

    @Test
    fun `장바구니에서 다시 구매하면 새 단가와 수량으로 독립적인 주문서를 만들고 재고는 그대로다`() {
        val productId = product(10_000)
        val skuId = skuOf(productId)
        val user = orderApi.asUser(1)
        cartAdd(user, skuId, 1)
        val first = checkoutIdOf(createCheckout(user, skuId))

        changePrice(productId, 12_000)
        cartAdd(user, skuId, 1)
        val next = createCheckout(user, skuId)

        (checkoutIdOf(next) != first) shouldBe true
        amount(next, "payAmount") shouldBe 24_000L
        itemsOf(next).single()["quantity"] shouldBe 2
        val original = user.get("/api/v1/checkouts/$first")
        amount(original, "payAmount") shouldBe 10_000L
        itemsOf(original).single()["quantity"] shouldBe 1
        skuStock(skuId) shouldBe 100
    }

    @Test
    fun `조회는 가격이 바뀐 품목과 판매가 멈춘 품목을 알려 주고 얼린 값은 바꾸지 않는다`() {
        val productId = product(10_000)
        val sku = skuOf(productId)
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 1)
        val checkoutId = checkoutIdOf(createCheckout(user, sku))
        changePrice(productId, 12_000)

        val response = user.get("/api/v1/checkouts/$checkoutId")

        response.status shouldBe 200
        response.map["priceChanged"] shouldBe true
        itemsOf(response).single()["unitPrice"] shouldBe 10_000
        itemsOf(response).single()["currentUnitPrice"] shouldBe 12_000
        itemsOf(response).single()["priceChanged"] shouldBe true
        amount(response, "totalAmount") shouldBe 10_000
    }

    @Test
    fun `남의 주문서나 없는 주문서는 404 CHECKOUT_NOT_FOUND이고 토큰이 없으면 401이다`() {
        val sku = skuOf(product(10_000))
        cartAdd(orderApi.asUser(1), sku, 1)
        val checkoutId = checkoutIdOf(createCheckout(orderApi.asUser(1), sku))

        listOf(
            orderApi.asUser(2).get("/api/v1/checkouts/$checkoutId"),
            orderApi.asUser(2).put("/api/v1/checkouts/$checkoutId/coupon", mapOf("userCouponId" to null)),
            orderApi.asUser(1).get("/api/v1/checkouts/999999"),
        ).forEach { response ->
            response.status shouldBe 404
            response.map["code"] shouldBe "CHECKOUT_NOT_FOUND"
        }
        orderApi.get("/api/v1/checkouts/$checkoutId").status shouldBe 401
    }

    @Test
    fun `유효 시간이 지나면 조회는 EXPIRED로 보이고 쿠폰 고르기는 409 CHECKOUT_EXPIRED다`() {
        val sku = skuOf(product(10_000))
        val user = orderApi.asUser(1)
        cartAdd(user, sku, 1)
        issued(template(), 1)
        val checkoutId = checkoutIdOf(createCheckout(user, sku))
        TestClock.advance(Duration.ofMinutes(30))

        val response = user.get("/api/v1/checkouts/$checkoutId")
        val selection = user.put("/api/v1/checkouts/$checkoutId/coupon", mapOf("userCouponId" to null))

        response.map["status"] shouldBe "EXPIRED"
        couponsOf(response) shouldBe emptyList<Any>()
        selection.status shouldBe 409
        selection.map["code"] shouldBe "CHECKOUT_EXPIRED"
    }
}
