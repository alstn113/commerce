package commerce.coupon.presentation

import commerce.system.support.AbstractApiTest
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class CouponControllerApiTest : AbstractApiTest() {
    @Test
    fun `토큰 없이 내 쿠폰을 보거나 발급받으면 401과 UNAUTHORIZED를 준다`() {
        val templateId = template()
        val coupons = couponApi.get("/users/me/coupons")
        coupons.status shouldBe 401
        coupons.map["code"] shouldBe "UNAUTHORIZED"
        couponApi.post("/coupon-templates/$templateId/issue").status shouldBe 401
    }

    @Test
    fun `쿠폰은 토큰의 사용자에게 발급하고 내 쿠폰 목록에는 그 사용자 것만 보인다`() {
        val userCouponId = issued(template(), 1)
        val mine = couponApi.asUser(1).withHeader("X-User-Id", "2").get("/users/me/coupons").body as List<*>
        mine.map { coupon -> ((coupon as Map<*, *>)["userCouponId"] as Number).toLong() } shouldBe listOf(userCouponId)
        (couponApi.asUser(2).get("/users/me/coupons").body as List<*>).size shouldBe 0
    }

    @Test
    fun `같은 명령을 다시 보내면 저장된 응답을 주고 같은 순번에 다른 본문이면 422를 준다`() {
        val userCouponId = issued(template(), 1)
        val body = mapOf("orderId" to 1, "paymentAttemptId" to "a1", "userId" to 1, "finalOrderAmount" to 20_000)
        val first = coupon.post("/internal/coupons/$userCouponId/reserve", body)
        val again = coupon.post("/internal/coupons/$userCouponId/reserve", body)
        again.status shouldBe 200
        again.body["discountAmount"] shouldBe first.body["discountAmount"]
        again.body["replayed"] shouldBe true
        val changedBody = body + ("finalOrderAmount" to 30_000)
        coupon.post("/internal/coupons/$userCouponId/reserve", changedBody).body["code"] shouldBe "IDEMPOTENCY_MISMATCH"

        val usageId = first.body["usageId"]
        val confirmBody = mapOf("discountAmount" to 3000, "seq" to 2)
        coupon.post("/internal/usages/$usageId/confirm", confirmBody).status shouldBe 200
        coupon.post("/internal/usages/$usageId/confirm", confirmBody).body["replayed"] shouldBe true
        couponStatus(userCouponId) shouldBe "USED"
        val usages = couponApi.get("/internal/usages?usageId=$usageId").map["usages"] as List<*>
        val commands = (usages.single() as Map<*, *>)["commands"] as List<*>
        commands.map { command -> (command as Map<*, *>)["seq"] } shouldBe listOf(1, 2)
    }

    @Test
    fun `규칙과 다른 표기의 usageId로 온 해제는 거부한다`() {
        val userCouponId = issued(template(), 1)
        val releaseBody = mapOf("reason" to "PAYMENT_FAILED", "seq" to 3)
        coupon.post("/internal/usages/a_0$userCouponId/release", releaseBody).status shouldBe 400
        coupon.post("/internal/usages/a_$userCouponId/release", releaseBody).body["tombstone"] shouldBe true
    }
}
