package com.commerce.coupon.presentation

import com.commerce.coupon.CouponIntegrationTest
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ErrorResponseApiTest : CouponIntegrationTest() {
    private fun templateBody(vararg overrides: Pair<String, Any?>): Map<String, Any?> {
        return mapOf(
            "name" to "t",
            "discountType" to "FIXED",
            "discountValue" to 1000,
            "minOrderAmount" to 0,
            "maxIssueCount" to 10,
            "validDays" to 30,
        ) +
            overrides
    }

    @Test
    fun `없는 경로 틀린 메서드 깨진 JSON은 서비스 오류 계약의 본문을 준다`() {
        val user = couponApi.asUser(1)

        val notFound = user.get("/api/v1/none")
        notFound.status shouldBe 404
        notFound.body shouldBe mapOf("code" to "NOT_FOUND")

        val wrongMethod = user.get("/api/v1/coupon-templates/1/issue")
        wrongMethod.status shouldBe 405
        wrongMethod.body shouldBe mapOf("code" to "METHOD_NOT_ALLOWED")

        val malformed = couponApi.asAdmin().post("/api/v1/coupon-templates", "{")
        malformed.status shouldBe 400
        malformed.body shouldBe mapOf("code" to "BAD_REQUEST")

        val internalNotFound = coupon.get("/internal/v1/none")
        internalNotFound.status shouldBe 404
        internalNotFound.body shouldBe mapOf("code" to "NOT_FOUND")
    }

    @Test
    fun `쿠폰 템플릿 입력이 틀리면 400과 틀린 필드 이름만 주고 템플릿을 만들지 않는다`() {
        val admin = couponApi.asAdmin()
        val invalidBodies = listOf(
            "name" to templateBody("name" to " "),
            "discountType" to templateBody("discountType" to "PERCENT"),
            "discountValue" to templateBody("discountValue" to 0),
            "discountValueWithinLimit" to templateBody("discountType" to "RATE", "discountValue" to 101),
            "maxDiscount" to templateBody("maxDiscount" to 0),
            "minOrderAmount" to templateBody("minOrderAmount" to -1),
            "maxIssueCount" to templateBody("maxIssueCount" to 0),
            "validDays" to templateBody("validDays" to 0),
            "validDays" to templateBody("validDays" to 366),
        )

        invalidBodies.forEach { (field, body) ->
            val response = admin.post("/api/v1/coupon-templates", body)
            response.status shouldBe 400
            response.body shouldBe mapOf("code" to "BAD_REQUEST", "field" to field)
        }
        couponDatabase.sql("SELECT COUNT(*) FROM coupon_templates").query(Int::class.java).single() shouldBe 0
    }
}
