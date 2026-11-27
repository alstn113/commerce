package commerce.system.support.acceptance

import commerce.system.support.AbstractAcceptanceTest
import io.kotest.matchers.shouldBe

class 쿠폰Steps(private val acceptanceTest: AbstractAcceptanceTest) {
    fun 정액_템플릿을_만든다(
        할인: Long,
        최소주문: Long = 0,
        유효일: Int = 30,
    ): Long {
        return acceptanceTest.template(
            value = 할인,
            min = 최소주문,
            validDays = 유효일,
        )
    }

    fun 발급한다(
        템플릿ID: Long,
        사용자: Long,
    ): Long {
        val response = acceptanceTest.couponApi.post(
            path = "/coupon-templates/$템플릿ID/issue",
            body = mapOf("userId" to 사용자),
        )
        response.status shouldBe 200
        return (response.map["userCouponId"] as Number).toLong()
    }

    fun 상태(
        사용자: Long,
        쿠폰ID: Long,
    ): String {
        @Suppress("UNCHECKED_CAST")
        val coupons = acceptanceTest.couponApi.get("/users/$사용자/coupons").body as List<Map<String, Any?>>
        return coupons.single { coupon -> (coupon["userCouponId"] as Number).toLong() == 쿠폰ID }["status"] as String
    }
}
