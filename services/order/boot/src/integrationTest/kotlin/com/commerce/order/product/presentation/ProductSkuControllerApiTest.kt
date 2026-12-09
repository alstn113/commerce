package com.commerce.order.product.presentation

import com.commerce.order.OrderIntegrationTest
import com.commerce.support.HttpResult
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ProductSkuControllerApiTest : OrderIntegrationTest() {
    private fun sku(
        first: String,
        second: String,
        price: Int = 10_000,
        availableQuantity: Int = 5,
    ): Map<String, Any?> {
        return mapOf(
            "firstOptionValue" to first,
            "secondOptionValue" to second,
            "price" to price,
            "stock" to availableQuantity,
        )
    }

    private fun optionProduct(): HttpResult {
        return orderApi.asAdmin().post(
            path = "/api/v1/products",
            body = mapOf(
                "name" to "옵션 상품",
                "optionNames" to listOf("색상", "사이즈"),
                "skus" to listOf(sku("빨강", "M"), sku("파랑", "M", price = 12_000, availableQuantity = 7)),
            ),
        )
    }

    private fun productCount(): Int {
        return orderDatabase.sql("SELECT COUNT(*) FROM products").query(Int::class.java).single()
    }

    private fun idsOf(response: HttpResult): Pair<Long, List<Long>> {
        return (response.map["productId"] as Number).toLong() to
            (response.map["skuIds"] as List<*>).map { skuId -> (skuId as Number).toLong() }
    }

    @Test
    fun `옵션 상품을 만들면 상품 id와 다른 SKU id가 순서대로 나오고 관리자 응답에 SKU가 실린다`() {
        val created = optionProduct()

        created.status shouldBe 200
        val (productId, skuIds) = idsOf(created)
        skuIds.size shouldBe 2
        skuIds.none { skuId -> skuId == productId } shouldBe true
        val changed = orderApi.asAdmin().patch(
            "/api/v1/products/$productId",
            mapOf("optionNames" to listOf("컬러", "크기")),
        )
        changed.status shouldBe 200
        changed.map["optionNames"] shouldBe listOf("컬러", "크기")
        changed.map["price"] shouldBe 10_000
        changed.map["stock"] shouldBe 12
        @Suppress("UNCHECKED_CAST")
        val skus = changed.map["skus"] as List<Map<String, Any?>>
        skus.map { sku -> sku.keys } shouldBe List(2) {
            setOf("skuId", "firstOptionValue", "secondOptionValue", "price", "stock", "status")
        }
        skus.map { sku -> sku["firstOptionValue"] } shouldBe listOf("빨강", "파랑")
        skus.map { sku -> sku["status"] } shouldBe listOf("ON_SALE", "ON_SALE")
    }

    @Test
    fun `상품 등록 입력은 기본 SKU와 SKU 목록 중 하나만 받는다`() {
        val admin = orderApi.asAdmin()
        val one = listOf(sku("빨강", "M"))

        listOf(
            mapOf("name" to "상품"),
            mapOf("name" to "상품", "price" to 1_000),
            mapOf("name" to "상품", "stock" to 1),
            mapOf("name" to "상품", "price" to 1_000, "stock" to 1, "skus" to one),
            mapOf("name" to "상품", "skus" to null),
            mapOf("name" to "상품", "price" to 1_000, "stock" to 1, "skus" to null),
            mapOf("name" to "상품", "price" to 1_000, "stock" to 1, "optionNames" to emptyList<String>()),
            mapOf("name" to "상품", "skus" to emptyList<Any>()),
            mapOf("name" to "상품", "skus" to one, "price" to 1_000),
            mapOf("name" to "상품", "price" to 1_000, "stock" to 1, "optionNames" to listOf("색상")),
            mapOf("name" to "상품", "optionNames" to listOf("a", "b", "c"), "skus" to one),
            mapOf("name" to "상품", "skus" to List(101) { index -> sku("옵션$index", "") }),
            mapOf("name" to "상품", "skus" to listOf(mapOf("firstOptionValue" to "빨강", "price" to 0, "stock" to 1))),
        ).forEach { body -> admin.post("/api/v1/products", body).status shouldBe 400 }

        productCount() shouldBe 0
    }

    @Test
    fun `옵션 축에 맞지 않는 값은 400 INVALID_SKU_OPTIONS이고 같은 조합은 409 SKU_OPTION_CONFLICT다`() {
        val admin = orderApi.asAdmin()

        val invalid = admin.post(
            path = "/api/v1/products",
            body = mapOf("name" to "상품", "optionNames" to listOf("색상"), "skus" to listOf(sku("빨강", "M"))),
        )
        invalid.status shouldBe 400
        invalid.map["code"] shouldBe "INVALID_SKU_OPTIONS"
        val conflict = admin.post(
            path = "/api/v1/products",
            body = mapOf(
                "name" to "상품",
                "optionNames" to listOf("색상"),
                "skus" to listOf(sku("빨강", ""), sku("빨강", "")),
            ),
        )
        conflict.status shouldBe 409
        conflict.map["code"] shouldBe "SKU_OPTION_CONFLICT"
        productCount() shouldBe 0
    }

    @Test
    fun `상품 PATCH는 값이 있든 명시한 null이든 price를 받지 않는다`() {
        val (productId, _) = idsOf(optionProduct())
        val admin = orderApi.asAdmin()

        admin.patch("/api/v1/products/$productId", mapOf("price" to null)).status shouldBe 400
        admin.patch("/api/v1/products/$productId", mapOf("price" to 12_000)).status shouldBe 400
        admin.patch("/api/v1/products/$productId", mapOf("name" to "새 이름")).status shouldBe 200
    }

    @Test
    fun `옵션 축 이름이 비었거나 길면 등록과 수정 모두 400 INVALID_SKU_OPTIONS이고 상품은 그대로다`() {
        val admin = orderApi.asAdmin()
        val oneAxis = admin.post(
            path = "/api/v1/products",
            body = mapOf("name" to "상품", "optionNames" to listOf("색상"), "skus" to listOf(sku("빨강", ""))),
        )
        val (productId, _) = idsOf(oneAxis)
        val invalidNames = listOf(listOf(" "), listOf(""), listOf("가".repeat(21)))

        invalidNames.forEach { optionNames ->
            val created = admin.post(
                path = "/api/v1/products",
                body = mapOf("name" to "새 상품", "optionNames" to optionNames, "skus" to listOf(sku("빨강", ""))),
            )
            created.status shouldBe 400
            created.map["code"] shouldBe "INVALID_SKU_OPTIONS"
            val changed = admin.patch("/api/v1/products/$productId", mapOf("optionNames" to optionNames))
            changed.status shouldBe 400
            changed.map["code"] shouldBe "INVALID_SKU_OPTIONS"
        }

        val nullName = listOf<String?>(null)
        admin
            .post(
                path = "/api/v1/products",
                body = mapOf("name" to "새 상품", "optionNames" to nullName, "skus" to listOf(sku("빨강", ""))),
            ).status shouldBe 400
        admin.patch("/api/v1/products/$productId", mapOf("optionNames" to nullName)).status shouldBe 400
        productCount() shouldBe 1
        productVersion(productId) shouldBe 1
        admin.patch("/api/v1/products/$productId", mapOf("optionNames" to listOf(" 컬러 "))).let { response ->
            response.status shouldBe 200
            response.map["optionNames"] shouldBe listOf("컬러")
        }
    }

    @Test
    fun `SKU 경로 세 개는 관리자만 쓰고 일반 사용자는 403과 FORBIDDEN, 토큰이 없으면 401이다`() {
        val (productId, skuIds) = idsOf(optionProduct())
        val skuPath = "/api/v1/products/$productId/skus/${skuIds.first()}"
        val addBody = mapOf("price" to 9_000, "stock" to 1, "firstOptionValue" to "초록", "secondOptionValue" to "S")
        val changeBody = mapOf("price" to 8_000)

        orderApi.post("/api/v1/products/$productId/skus", addBody).status shouldBe 401
        orderApi.patch(skuPath, changeBody).status shouldBe 401
        orderApi.delete(skuPath).status shouldBe 401
        val forbidden = orderApi.asUser(1).post("/api/v1/products/$productId/skus", addBody)
        forbidden.status shouldBe 403
        forbidden.map["code"] shouldBe "FORBIDDEN"
        orderApi.asUser(1).patch(skuPath, changeBody).status shouldBe 403
        orderApi.asUser(1).delete(skuPath).status shouldBe 403
        productVersion(productId) shouldBe 1

        val admin = orderApi.asAdmin()
        val added = admin.post("/api/v1/products/$productId/skus", addBody)
        added.status shouldBe 200
        added.map.keys shouldBe setOf("skuId", "version")
        added.map["version"] shouldBe 2
        val changed = admin.patch(skuPath, changeBody)
        changed.status shouldBe 200
        changed.map["version"] shouldBe 3
        changed.map["price"] shouldBe 8_000
        admin.delete(skuPath).status shouldBe 204
        productVersion(productId) shouldBe 4
    }

    @Test
    fun `관리자는 SKU 재고를 읽고 절대값으로 조정하며 일반 사용자는 403이다`() {
        val (productId, skuIds) = idsOf(optionProduct())
        val skusPath = "/api/v1/products/$productId/skus"
        val admin = orderApi.asAdmin()

        orderApi.get(skusPath).status shouldBe 401
        orderApi.asUser(1).get(skusPath).status shouldBe 403
        val before = admin.get(skusPath)
        before.status shouldBe 200
        (before.map["skus"] as List<*>).map { sku -> (sku as Map<*, *>)["stock"] } shouldBe listOf(5, 7)

        val changed = admin.patch("$skusPath/${skuIds.first()}", mapOf("stock" to 42))
        changed.status shouldBe 200
        val after = admin.get(skusPath)
        (after.map["skus"] as List<*>).map { sku -> (sku as Map<*, *>)["stock"] } shouldBe listOf(42, 7)
        admin.patch("$skusPath/${skuIds.first()}", mapOf("stock" to -1)).status shouldBe 400
    }

    @Test
    fun `SKU 관리 오류는 정해진 상태와 코드로 답한다`() {
        val (productId, skuIds) = idsOf(optionProduct())
        val (otherProductId, otherSkuIds) = idsOf(optionProduct())
        val admin = orderApi.asAdmin()
        val skuPath = "/api/v1/products/$productId/skus/${skuIds.first()}"

        admin
            .patch(
                "/api/v1/products/$productId/skus/${otherSkuIds.first()}",
                mapOf("price" to 1_000),
            ).let { response ->
                response.status shouldBe 404
                response.map["code"] shouldBe "SKU_NOT_FOUND"
            }
        admin.delete("/api/v1/products/$otherProductId/skus/${skuIds.first()}").status shouldBe 404
        admin
            .post(
                path = "/api/v1/products/$productId/skus",
                body = mapOf("price" to 1_000, "stock" to 1, "firstOptionValue" to "빨강", "secondOptionValue" to "m"),
            ).let { response ->
                response.status shouldBe 409
                response.map["code"] shouldBe "SKU_OPTION_CONFLICT"
            }
        admin.patch(skuPath, mapOf("status" to "DELETED")).let { response ->
            response.status shouldBe 400
            response.map["code"] shouldBe "INVALID_SKU_STATUS"
        }
        admin.patch(skuPath, mapOf("price" to 0)).status shouldBe 400
        admin.patch(skuPath, mapOf("status" to "UNKNOWN")).status shouldBe 400
        admin.delete("$skuPath?expectedVersion=9").let { response ->
            response.status shouldBe 409
            response.map["code"] shouldBe "PRODUCT_VERSION_CONFLICT"
        }
        admin.delete("/api/v1/products/$productId?expectedVersion=9").status shouldBe 409
        admin.delete(skuPath).status shouldBe 204
        admin.delete("/api/v1/products/$productId/skus/${skuIds.last()}").let { response ->
            response.status shouldBe 409
            response.map["code"] shouldBe "LAST_SKU_REQUIRED"
        }
    }

    @Test
    fun `상품 PATCH는 price를 받지 않고 옵션 축 수를 바꾸는 요청은 400이다`() {
        val (productId, _) = idsOf(optionProduct())
        val admin = orderApi.asAdmin()

        admin.patch("/api/v1/products/$productId", mapOf("price" to 12_000)).status shouldBe 400
        admin.patch("/api/v1/products/$productId", mapOf("optionNames" to listOf("색상"))).let { response ->
            response.status shouldBe 400
            response.map["code"] shouldBe "INVALID_SKU_OPTIONS"
        }
        productVersion(productId) shouldBe 1
    }
}
