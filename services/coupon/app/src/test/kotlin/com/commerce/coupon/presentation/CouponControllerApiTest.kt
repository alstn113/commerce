package com.commerce.coupon.presentation

import com.commerce.coupon.CouponIntegrationTest
import com.commerce.coupon.config.InternalServiceAuthorizationManager.Companion.INTERNAL_SERVICE_TOKEN_HEADER
import com.commerce.support.InternalService
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class CouponControllerApiTest : CouponIntegrationTest() {
    @Test
    fun `토큰 없이 내 쿠폰을 보거나 발급받으면 401과 UNAUTHORIZED를 준다`() {
        val templateId = template()
        val coupons = couponApi.get("/api/v1/users/me/coupons")
        coupons.status shouldBe 401
        coupons.map["code"] shouldBe "UNAUTHORIZED"
        couponApi.post("/api/v1/coupon-templates/$templateId/issue").status shouldBe 401
    }

    @Test
    fun `쿠폰은 토큰의 사용자에게 발급하고 내 쿠폰 목록에는 그 사용자 것만 보인다`() {
        val userCouponId = issued(template(), 1)
        val mine = couponApi.asUser(1).withHeader("X-User-Id", "2").get("/api/v1/users/me/coupons").body as List<*>
        mine.map { coupon -> ((coupon as Map<*, *>)["userCouponId"] as Number).toLong() } shouldBe listOf(userCouponId)
        (couponApi.asUser(2).get("/api/v1/users/me/coupons").body as List<*>).size shouldBe 0
    }

    @Test
    fun `같은 명령을 다시 보내면 저장된 응답을 주고 같은 순번에 다른 본문이면 422를 준다`() {
        val userCouponId = issued(template(), 1)
        val body = mapOf("orderId" to 1, "paymentAttemptId" to "a1", "userId" to 1, "finalOrderAmount" to 20_000)
        val first = coupon.post("/internal/v1/coupons/$userCouponId/reserve", body)
        val again = coupon.post("/internal/v1/coupons/$userCouponId/reserve", body)
        again.status shouldBe 200
        again.map["discountAmount"] shouldBe first.map["discountAmount"]
        again.map["replayed"] shouldBe true
        val changedBody = body + ("finalOrderAmount" to 30_000)
        coupon.post("/internal/v1/coupons/$userCouponId/reserve", changedBody).map["code"] shouldBe
            "IDEMPOTENCY_MISMATCH"

        val usageId = first.map["usageId"]
        val confirmBody = mapOf("discountAmount" to 3000, "seq" to 2)
        coupon.post("/internal/v1/usages/$usageId/confirm", confirmBody).status shouldBe 200
        coupon.post("/internal/v1/usages/$usageId/confirm", confirmBody).map["replayed"] shouldBe true
        couponStatus(userCouponId) shouldBe "USED"
        val usages = coupon.get("/internal/v1/usages?usageId=$usageId").map["usages"] as List<*>
        val commands = (usages.single() as Map<*, *>)["commands"] as List<*>
        commands.map { command -> (command as Map<*, *>)["seq"] } shouldBe listOf(1, 2)
    }

    @Test
    fun `쿠폰 템플릿은 관리자만 만들고 일반 사용자는 403과 FORBIDDEN을 받는다`() {
        val body = mapOf(
            "name" to "t",
            "discountType" to "FIXED",
            "discountValue" to 1000,
            "minOrderAmount" to 0,
            "maxIssueCount" to 10,
            "validDays" to 30,
        )
        val byUser = couponApi.asUser(1).post(path = "/api/v1/coupon-templates", body = body)
        byUser.status shouldBe 403
        byUser.map["code"] shouldBe "FORBIDDEN"
        val byAdmin = couponApi.asAdmin().post(path = "/api/v1/coupon-templates", body = body)
        byAdmin.status shouldBe 200
        byAdmin.map.containsKey("templateId") shouldBe true
    }

    @Test
    fun `서비스 토큰이 없거나 틀린 내부 호출은 401을 주고 맞는 토큰만 컨트롤러까지 간다`() {
        val path = "/internal/v1/usages?usageId=a_1"
        val missing = couponApi.get(path)
        missing.status shouldBe 401
        missing.map["code"] shouldBe "UNAUTHORIZED"
        couponApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, "wrong-token").get(path).status shouldBe 401
        val passed = couponApi.withHeader(INTERNAL_SERVICE_TOKEN_HEADER, InternalService.TOKEN).get(path)
        passed.status shouldBe 404
        passed.map["code"] shouldBe "USAGE_NOT_FOUND"
    }

    @Test
    fun `규칙과 다른 표기의 usageId로 온 해제는 거부한다`() {
        val userCouponId = issued(template(), 1)
        val releaseBody = mapOf("reason" to "PAYMENT_FAILED", "seq" to 3)
        coupon.post("/internal/v1/usages/a_0$userCouponId/release", releaseBody).status shouldBe 400
        coupon.post("/internal/v1/usages/a_$userCouponId/release", releaseBody).map["tombstone"] shouldBe true
    }
}
