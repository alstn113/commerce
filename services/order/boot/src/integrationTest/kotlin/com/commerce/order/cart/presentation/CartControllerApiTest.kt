package com.commerce.order.cart.presentation

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.product.application.dto.ChangeSkuCommand
import com.commerce.order.product.application.dto.NewSku
import com.commerce.order.product.domain.SkuStatus
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.util.UUID

class CartControllerApiTest : OrderIntegrationTest() {
    @Test
    fun `장바구니는 SKU id 경로로 담고 응답에 SKU와 옵션 요약과 구매 가능 여부가 실린다`() {
        val created = productWithSkus(
            skus = listOf(
                NewSku(price = 10_000, availableQuantity = 5, firstOptionValue = "빨강", secondOptionValue = "M"),
                NewSku(price = 12_000, availableQuantity = 1, firstOptionValue = "파랑", secondOptionValue = "M"),
            ),
        )
        val (redMedium, blueMedium) = created.skuIds
        val user = orderApi.asUser(1)

        user.post("/api/v1/cart/items/$redMedium", mapOf("quantity" to 2)).status shouldBe 200
        user.post("/api/v1/cart/items/$blueMedium", mapOf("quantity" to 2)).status shouldBe 200

        val cart = user.get("/api/v1/cart")
        cart.status shouldBe 200
        @Suppress("UNCHECKED_CAST")
        val lines = cart.body as List<Map<String, Any?>>
        lines.map { line -> line.keys } shouldBe List(2) {
            setOf(
                "skuId",
                "productId",
                "name",
                "optionSummary",
                "price",
                "quantity",
                "purchasable",
                "unavailableReason",
            )
        }
        lines.map { line -> (line["skuId"] as Number).toLong() } shouldBe listOf(redMedium, blueMedium)
        lines.map { line -> (line["productId"] as Number).toLong() }.distinct() shouldBe listOf(created.productId)
        lines.map { line -> line["optionSummary"] } shouldBe listOf("색상: 빨강 / 사이즈: M", "색상: 파랑 / 사이즈: M")
        lines.map { line -> line["purchasable"] } shouldBe listOf(true, false)
        lines.map { line -> line["unavailableReason"] } shouldBe listOf(null, "OUT_OF_STOCK")
    }

    @Test
    fun `없는 SKU는 404, 판매 불가 SKU는 409, 한도 초과는 409, 수량이 0 이하이면 400이다`() {
        val created = productWithSkus(
            skus = listOf(
                NewSku(price = 1_000, availableQuantity = 5, firstOptionValue = "정상"),
                NewSku(price = 1_000, availableQuantity = 5, firstOptionValue = "중지"),
            ),
            optionNames = listOf("옵션"),
        )
        val (fine, suspended) = created.skuIds
        changeSkuService(
            ChangeSkuCommand(productId = created.productId, skuId = suspended, status = SkuStatus.SUSPENDED),
        )
        val user = orderApi.asUser(1)

        user.post("/api/v1/cart/items/987654", mapOf("quantity" to 1)).let { response ->
            response.status shouldBe 404
            response.map["code"] shouldBe "SKU_NOT_FOUND"
        }
        user.post("/api/v1/cart/items/$suspended", mapOf("quantity" to 1)).let { response ->
            response.status shouldBe 409
            response.map["code"] shouldBe "SKU_UNAVAILABLE"
        }
        user.post("/api/v1/cart/items/$fine", mapOf("quantity" to 101)).let { response ->
            response.status shouldBe 409
            response.map["code"] shouldBe "CART_LIMIT_EXCEEDED"
        }
        user.post("/api/v1/cart/items/$fine", mapOf("quantity" to 0)).status shouldBe 400
        user.post("/api/v1/cart/items/$fine", mapOf("quantity" to -1)).status shouldBe 400
        user.put("/api/v1/cart/items/$suspended", mapOf("quantity" to 2)).status shouldBe 409
        user.put("/api/v1/cart/items/$suspended", mapOf("quantity" to 0)).status shouldBe 200
        user.delete("/api/v1/cart/items/$suspended").status shouldBe 200
    }

    @Test
    fun `수량 한도와 SKU 문제가 함께 있으면 POST와 PUT 모두 없는 SKU, 판매 불가, 한도 초과 순으로 답한다`() {
        val created = productWithSkus(
            skus = listOf(
                NewSku(price = 1_000, availableQuantity = 5, firstOptionValue = "정상"),
                NewSku(price = 1_000, availableQuantity = 5, firstOptionValue = "중지"),
            ),
            optionNames = listOf("옵션"),
        )
        val (fine, suspended) = created.skuIds
        changeSkuService(
            ChangeSkuCommand(productId = created.productId, skuId = suspended, status = SkuStatus.SUSPENDED),
        )
        val user = orderApi.asUser(1)
        val overLimit = mapOf("quantity" to 101)

        listOf(
            user.post("/api/v1/cart/items/987654", overLimit) to ("SKU_NOT_FOUND" to 404),
            user.put("/api/v1/cart/items/987654", overLimit) to ("SKU_NOT_FOUND" to 404),
            user.post("/api/v1/cart/items/$suspended", overLimit) to ("SKU_UNAVAILABLE" to 409),
            user.put("/api/v1/cart/items/$suspended", overLimit) to ("SKU_UNAVAILABLE" to 409),
            user.post("/api/v1/cart/items/$fine", overLimit) to ("CART_LIMIT_EXCEEDED" to 409),
            user.put("/api/v1/cart/items/$fine", overLimit) to ("CART_LIMIT_EXCEEDED" to 409),
        ).forEach { (response, expected) ->
            response.map["code"] shouldBe expected.first
            response.status shouldBe expected.second
        }
    }

    @Test
    fun `장바구니와 주문은 토큰 없이 쓸 수 없고 남의 장바구니는 보이지 않는다`() {
        val created =
            productWithSkus(skus = listOf(NewSku(price = 1_000, availableQuantity = 5)), optionNames = emptyList())
        val skuId = created.skuIds.single()

        orderApi.post("/api/v1/cart/items/$skuId", mapOf("quantity" to 1)).status shouldBe 401
        orderApi.get("/api/v1/cart").status shouldBe 401
        orderApi.asUser(1).post("/api/v1/cart/items/$skuId", mapOf("quantity" to 1)).status shouldBe 200

        (orderApi.asUser(2).get("/api/v1/cart").body as List<*>).size shouldBe 0
    }

    @Test
    fun `주문 응답의 품목에는 SKU와 옵션 요약이 실리고 부분 취소는 품목 id로 한다`() {
        val created = productWithSkus(
            skus = listOf(
                NewSku(price = 10_000, availableQuantity = 5, firstOptionValue = "빨강", secondOptionValue = "M"),
                NewSku(price = 12_000, availableQuantity = 5, firstOptionValue = "파랑", secondOptionValue = "M"),
            ),
        )
        val (redMedium, blueMedium) = created.skuIds
        val user = orderApi.asUser(1)
        user.post("/api/v1/cart/items/$redMedium", mapOf("quantity" to 1)).status shouldBe 200
        user.post("/api/v1/cart/items/$blueMedium", mapOf("quantity" to 1)).status shouldBe 200

        val orderId = placeOrder(userId = 1, skuIds = setOf(redMedium, blueMedium))
        pay(orderId = orderId, userId = 1).code shouldBe "PAID"

        @Suppress("UNCHECKED_CAST")
        val items = user.get("/api/v1/orders/$orderId").map["items"] as List<Map<String, Any?>>
        items.map { item -> (item["skuId"] as Number).toLong() } shouldBe listOf(redMedium, blueMedium)
        items.map { item -> item["optionSummary"] } shouldBe listOf("색상: 빨강 / 사이즈: M", "색상: 파랑 / 사이즈: M")
        val redItemId = (items.first()["itemId"] as Number).toLong()
        user
            .withHeader("Idempotency-Key", UUID.randomUUID().toString())
            .post("/api/v1/orders/$orderId/cancel", mapOf("quantities" to mapOf("$redItemId" to 1)))
            .status shouldBe 200
        skuStock(redMedium) shouldBe 5
        skuStock(blueMedium) shouldBe 4
    }

    @Test
    fun `판매 불가 줄이 있는 장바구니로 주문서를 만들면 409 SKU_UNAVAILABLE이고 한도를 넘으면 409 CART_LIMIT_EXCEEDED다`() {
        val created = productWithSkus(
            skus = listOf(
                NewSku(price = 1_000, availableQuantity = 5, firstOptionValue = "정상"),
                NewSku(price = 1_000, availableQuantity = 5, firstOptionValue = "중지"),
            ),
            optionNames = listOf("옵션"),
        )
        val (fine, suspended) = created.skuIds
        val user = orderApi.asUser(1)
        user.post("/api/v1/cart/items/$fine", mapOf("quantity" to 1)).status shouldBe 200
        user.post("/api/v1/cart/items/$suspended", mapOf("quantity" to 1)).status shouldBe 200
        changeSkuService(
            ChangeSkuCommand(productId = created.productId, skuId = suspended, status = SkuStatus.SUSPENDED),
        )

        user.post("/api/v1/checkouts", mapOf("skuIds" to listOf(fine, suspended))).let { response ->
            response.status shouldBe 409
            response.map shouldBe mapOf("code" to "SKU_UNAVAILABLE")
        }
        skuStock(fine) shouldBe 5
        user.delete("/api/v1/cart/items/$suspended").status shouldBe 200
        orderDatabase.sql("UPDATE cart_items SET quantity = 301 WHERE user_id = 1").update()
        user.post("/api/v1/checkouts", mapOf("skuIds" to listOf(fine))).map["code"] shouldBe "CART_LIMIT_EXCEEDED"
    }
}
