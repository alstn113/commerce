package com.commerce.order.checkout.application

import com.commerce.order.OrderIntegrationTest
import com.commerce.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration

class PurgeExpiredCheckoutsServiceIT : OrderIntegrationTest() {
    @Autowired lateinit var purgeExpiredCheckoutsService: PurgeExpiredCheckoutsService

    private fun checkoutOf(userId: Long): Long {
        val skuId = skuOf(product(10_000))
        val user = orderApi.asUser(userId)
        user.post("/api/v1/cart/items/$skuId", mapOf("quantity" to 1)).status shouldBe 200
        val response = user.post("/api/v1/checkouts", mapOf("skuIds" to listOf(skuId)))
        response.status shouldBe 201
        return (response.map["checkoutId"] as Number).toLong()
    }

    private fun count(table: String): Int {
        return orderDatabase.sql("SELECT COUNT(*) FROM $table").query(Int::class.java).single()
    }

    @Test
    fun `만료 뒤 보관 기간이 지난 주문서만 품목과 함께 지우고 최근 주문서는 남긴다`() {
        val old = checkoutOf(1)
        TestClock.advance(Duration.ofDays(1).plusMinutes(31))
        val recent = checkoutOf(2)

        val purged = purgeExpiredCheckoutsService()

        purged shouldBe 1
        count("checkouts") shouldBe 1
        count("checkout_items") shouldBe 1
        orderApi.asUser(1).get("/api/v1/checkouts/$old").status shouldBe 404
        orderApi.asUser(2).get("/api/v1/checkouts/$recent").status shouldBe 200
    }

    @Test
    fun `만료됐어도 보관 기간 안이면 지우지 않고 EXPIRED로 조회된다`() {
        val checkoutId = checkoutOf(1)
        TestClock.advance(Duration.ofHours(2))

        purgeExpiredCheckoutsService() shouldBe 0

        count("checkouts") shouldBe 1
        orderApi.asUser(1).get("/api/v1/checkouts/$checkoutId").map["status"] shouldBe "EXPIRED"
    }
}
