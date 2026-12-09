package com.commerce.order.product.presentation

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.product.application.dto.ChangeSkuCommand
import com.commerce.order.product.application.dto.DeleteSkuCommand
import com.commerce.order.product.application.dto.NewSku
import com.commerce.order.product.domain.SkuStatus
import com.commerce.support.HttpResult
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ProductControllerApiTest : OrderIntegrationTest() {
    @Test
    fun `상품은 관리자만 만들고 일반 사용자는 403과 FORBIDDEN을 받는다`() {
        val body = mapOf("name" to "상품", "price" to 10_000, "stock" to 5)
        val byUser = orderApi.asUser(1).post(path = "/api/v1/products", body = body)
        byUser.status shouldBe 403
        byUser.map["code"] shouldBe "FORBIDDEN"
        val byAdmin = orderApi.asAdmin().post(path = "/api/v1/products", body = body)
        byAdmin.status shouldBe 200
        availableQuantity((byAdmin.map["productId"] as Number).toLong()) shouldBe 5
    }

    @Test
    fun `category 없이 등록해도 되고 기본 카테고리와 version 1 사건이 남는다`() {
        val withoutCategory = orderApi
            .asAdmin()
            .post(path = "/api/v1/products", body = mapOf("name" to "상품", "price" to 10_000, "stock" to 5))
        val withCategory = orderApi
            .asAdmin()
            .post(
                path = "/api/v1/products",
                body = mapOf("name" to "상품", "price" to 10_000, "stock" to 5, "category" to "cat-001"),
            )

        val firstId = (withoutCategory.map["productId"] as Number).toLong()
        val secondId = (withCategory.map["productId"] as Number).toLong()
        categoryOf(firstId) shouldBe "uncategorized"
        categoryOf(secondId) shouldBe "cat-001"
        productVersion(firstId) shouldBe 1
        productEvents(firstId).single()["type"].asString() shouldBe "PRODUCT_CREATED"
    }

    @Test
    fun `이름이 비었거나 가격이 0 이하이거나 재고가 음수이면 400이고 상품이 생기지 않는다`() {
        val admin = orderApi.asAdmin()

        admin.post("/api/v1/products", mapOf("name" to " ", "price" to 1_000, "stock" to 1)).status shouldBe 400
        admin.post("/api/v1/products", mapOf("name" to "상품", "price" to 0, "stock" to 1)).status shouldBe 400
        admin.post("/api/v1/products", mapOf("name" to "상품", "price" to 1_000, "stock" to -1)).status shouldBe 400
        val longName = "가".repeat(101)
        admin.post("/api/v1/products", mapOf("name" to longName, "price" to 1_000, "stock" to 1)).status shouldBe 400

        productCount() shouldBe 0
    }

    @Test
    fun `이름에 제어 문자가 있으면 생성과 수정이 400이고 상품은 그대로다`() {
        val productId = product(10_000)
        val admin = orderApi.asAdmin()
        val controlNames = listOf("a\u0000b", "줄\n바꿈", "탭\t", "\u0001", "\u007f삭제", "\u0085다음줄")

        controlNames.forEach { name ->
            admin.post("/api/v1/products", mapOf("name" to name, "price" to 1_000, "stock" to 1)).status shouldBe 400
            admin.patch("/api/v1/products/$productId", mapOf("name" to name)).status shouldBe 400
        }

        productCount() shouldBe 1
        productVersion(productId) shouldBe 1
        admin
            .post(
                "/api/v1/products",
                mapOf("name" to "공백 있는 이름 (GPS)", "price" to 1_000, "stock" to 1),
            ).status shouldBe
            200
    }

    @Test
    fun `관리자만 상품을 바꾸고 지울 수 있다`() {
        val productId = product(10_000)
        val path = "/api/v1/products/$productId"
        val body = mapOf("name" to "새 이름")

        orderApi.patch(path, body).status shouldBe 401
        orderApi.delete(path).status shouldBe 401
        orderApi.asUser(1).patch(path, body).status shouldBe 403
        orderApi.asUser(1).delete(path).status shouldBe 403
        productVersion(productId) shouldBe 1

        val changed = orderApi.asAdmin().patch(path, body)
        changed.status shouldBe 200
        changed.map["version"] shouldBe 2
        changed.map["name"] shouldBe "새 이름"
        changed.map["price"] shouldBe 10_000
        changed.map["status"] shouldBe "ON_SALE"
        (changed.map["skus"] as List<*>).size shouldBe 1
        orderApi.asAdmin().delete(path).status shouldBe 204
        productVersion(productId) shouldBe 3
    }

    @Test
    fun `expectedVersion이 다르면 409와 PRODUCT_VERSION_CONFLICT이고 같으면 바뀐다`() {
        val productId = product(10_000)
        val admin = orderApi.asAdmin()

        val conflict = admin.patch("/api/v1/products/$productId", mapOf("expectedVersion" to 9, "name" to "새 이름"))
        conflict.status shouldBe 409
        conflict.map["code"] shouldBe "PRODUCT_VERSION_CONFLICT"
        productVersion(productId) shouldBe 1

        admin.patch("/api/v1/products/$productId", mapOf("expectedVersion" to 1, "name" to "새 이름")).status shouldBe 200
    }

    @Test
    fun `없는 상품과 삭제된 상품은 바꾸거나 지울 수 없고 404와 PRODUCT_NOT_FOUND다`() {
        val productId = product(10_000)
        val admin = orderApi.asAdmin()
        admin.delete("/api/v1/products/$productId").status shouldBe 204

        val changeDeleted = admin.patch("/api/v1/products/$productId", mapOf("name" to "새 이름"))
        changeDeleted.status shouldBe 404
        changeDeleted.map["code"] shouldBe "PRODUCT_NOT_FOUND"
        admin.delete("/api/v1/products/$productId").status shouldBe 404
        admin.patch("/api/v1/products/987654", mapOf("name" to "새 이름")).status shouldBe 404
    }

    @Test
    fun `바꿀 값이 규칙을 어기면 400이고 상품은 그대로다`() {
        val productId = product(10_000)
        val admin = orderApi.asAdmin()
        val path = "/api/v1/products/$productId"

        admin.patch(path, mapOf("price" to 12_000)).status shouldBe 400
        admin.patch(path, mapOf("price" to 0)).status shouldBe 400
        admin.patch(path, mapOf("name" to " ")).status shouldBe 400
        admin.patch(path, mapOf("name" to "가".repeat(101))).status shouldBe 400
        admin.patch(path, mapOf("status" to "UNKNOWN")).status shouldBe 400

        productVersion(productId) shouldBe 1
    }

    @Test
    fun `상세는 누구나 보고 재고는 숫자 대신 soldOut만 보이고 판매중이 아니면 404다`() {
        val onSaleId = product(10_000, availableQuantity = 3)
        val soldOutId = product(20_000, availableQuantity = 0)
        val suspendedId = product(30_000)
        val deletedId = product(40_000)
        val admin = orderApi.asAdmin()
        admin.patch("/api/v1/products/$suspendedId", mapOf("status" to "SUSPENDED"))
        admin.delete("/api/v1/products/$deletedId")

        val onSale = orderApi.get("/api/v1/products/$onSaleId")
        onSale.status shouldBe 200
        onSale.map shouldBe mapOf(
            "productId" to onSaleId.toInt(),
            "name" to "p10000",
            "category" to "uncategorized",
            "price" to 10_000,
            "soldOut" to false,
            "optionNames" to emptyList<String>(),
            "skus" to listOf(
                mapOf(
                    "skuId" to skuOf(onSaleId).toInt(),
                    "firstOptionValue" to "",
                    "secondOptionValue" to "",
                    "price" to 10_000,
                    "soldOut" to false,
                ),
            ),
        )
        orderApi.get("/api/v1/products/$soldOutId").map["soldOut"] shouldBe true
        orderApi.get("/api/v1/products/$suspendedId").status shouldBe 404
        orderApi.get("/api/v1/products/$deletedId").status shouldBe 404
        val missing = orderApi.get("/api/v1/products/987654")
        missing.status shouldBe 404
        missing.map["code"] shouldBe "PRODUCT_NOT_FOUND"
    }

    @Test
    fun `목록은 판매중인 상품만 최신순 키 기반으로 인증 없이 준다`() {
        val ids = (1..5).map { index -> product(1_000L * index) }
        orderApi.asAdmin().patch("/api/v1/products/${ids[2]}", mapOf("status" to "SUSPENDED"))
        orderApi.asAdmin().delete("/api/v1/products/${ids[4]}")

        val first = orderApi.get("/api/v1/products?size=2")
        val second = orderApi.get("/api/v1/products?size=2&before=${first.map["nextBefore"]}")

        first.status shouldBe 200
        productIdsOf(first) shouldBe listOf(ids[3], ids[1])
        first.map["nextBefore"] shouldBe ids[1].toInt()
        productIdsOf(second) shouldBe listOf(ids[0])
        second.map["nextBefore"] shouldBe null
    }

    @Test
    fun `목록은 카테고리로 거를 수 있다`() {
        val admin = orderApi.asAdmin()
        val first = admin.post(
            "/api/v1/products",
            mapOf(
                "name" to "a",
                "price" to 1_000,
                "stock" to 1,
                "category" to "cat-1",
            ),
        )
        admin.post("/api/v1/products", mapOf("name" to "b", "price" to 1_000, "stock" to 1, "category" to "cat-2"))

        val response = orderApi.get("/api/v1/products?category=cat-1")

        productIdsOf(response) shouldBe listOf((first.map["productId"] as Number).toLong())
    }

    @Test
    fun `size가 상한을 넘거나 0 이하이면 400이다`() {
        orderApi.get("/api/v1/products?size=51").status shouldBe 400
        orderApi.get("/api/v1/products?size=0").status shouldBe 400
        orderApi.get("/api/v1/products?size=50").status shouldBe 200
    }

    @Test
    fun `관리자 목록은 인증과 관리자 권한을 요구한다`() {
        orderApi.get("/api/v1/admin/products").status shouldBe 401
        orderApi.asUser(1).get("/api/v1/admin/products").status shouldBe 403
    }

    @Test
    fun `관리자 목록은 판매 중지 상품을 포함하고 상태 필터와 커서를 적용한다`() {
        val admin = orderApi.asAdmin()
        val ids = (1..5).map { index -> product(1_000L * index) }
        admin.patch("/api/v1/products/${ids[1]}", mapOf("status" to "SUSPENDED")).status shouldBe 200
        admin.patch("/api/v1/products/${ids[3]}", mapOf("status" to "SUSPENDED")).status shouldBe 200
        admin.delete("/api/v1/products/${ids[4]}").status shouldBe 204

        val first = admin.get("/api/v1/admin/products?status=SUSPENDED&size=1")
        val second = admin.get("/api/v1/admin/products?status=SUSPENDED&size=1&before=${first.map["nextBefore"]}")

        productIdsOf(first) shouldBe listOf(ids[3])
        productIdsOf(second) shouldBe listOf(ids[1])
        second.map["nextBefore"] shouldBe null
        productIdsOf(admin.get("/api/v1/admin/products")) shouldBe listOf(ids[3], ids[2], ids[1], ids[0])
        productIdsOf(admin.get("/api/v1/admin/products?status=ON_SALE")) shouldBe listOf(ids[2], ids[0])
        orderApi.get("/api/v1/products/${ids[3]}").status shouldBe 404
        admin.patch("/api/v1/products/${ids[3]}", mapOf("status" to "ON_SALE")).status shouldBe 200
        orderApi.get("/api/v1/products/${ids[3]}").status shouldBe 200
    }

    @Test
    fun `관리자 목록은 지원하지 않는 상태와 커서 및 크기 범위를 거절한다`() {
        val admin = orderApi.asAdmin()
        admin.get("/api/v1/admin/products?status=DELETED").status shouldBe 400
        admin.get("/api/v1/admin/products?before=0").status shouldBe 400
        admin.get("/api/v1/admin/products?size=51").status shouldBe 400
    }

    private fun productIdsOf(response: HttpResult): List<Long> {
        return (response.map["items"] as List<*>).map { item -> ((item as Map<*, *>)["productId"] as Number).toLong() }
    }

    private fun categoryOf(productId: Long): String {
        return orderDatabase
            .sql("SELECT category FROM products WHERE id = ?")
            .param(productId)
            .query(String::class.java)
            .single()
    }

    private fun productCount(): Int {
        return orderDatabase.sql("SELECT COUNT(*) FROM products").query(Int::class.java).single()
    }

    @Test
    fun `옵션 상품 상세는 판매중인 SKU만 id 순서로 보여 주고 대표가와 SKU별 품절을 알려 준다`() {
        val created = productWithSkus(
            skus = listOf(
                NewSku(price = 12_000, availableQuantity = 0, firstOptionValue = "파랑", secondOptionValue = "M"),
                NewSku(price = 10_000, availableQuantity = 3, firstOptionValue = "빨강", secondOptionValue = "M"),
                NewSku(price = 9_000, availableQuantity = 3, firstOptionValue = "초록", secondOptionValue = "M"),
                NewSku(price = 8_000, availableQuantity = 3, firstOptionValue = "노랑", secondOptionValue = "M"),
            ),
        )
        val (blue, red, green, yellow) = created.skuIds
        changeSkuService(ChangeSkuCommand(productId = created.productId, skuId = green, status = SkuStatus.SUSPENDED))
        deleteSkuService(DeleteSkuCommand(productId = created.productId, skuId = yellow))

        val detail = orderApi.get("/api/v1/products/${created.productId}")

        detail.status shouldBe 200
        detail.map["price"] shouldBe 10_000
        detail.map["soldOut"] shouldBe false
        detail.map["optionNames"] shouldBe listOf("색상", "사이즈")
        @Suppress("UNCHECKED_CAST")
        val skus = detail.map["skus"] as List<Map<String, Any?>>
        skus.map { sku -> (sku["skuId"] as Number).toLong() } shouldBe listOf(blue, red)
        skus.map { sku -> sku["soldOut"] } shouldBe listOf(true, false)
        skus.map { sku -> sku["firstOptionValue"] } shouldBe listOf("파랑", "빨강")
        skus.first().keys shouldBe setOf("skuId", "firstOptionValue", "secondOptionValue", "price", "soldOut")
    }
}
