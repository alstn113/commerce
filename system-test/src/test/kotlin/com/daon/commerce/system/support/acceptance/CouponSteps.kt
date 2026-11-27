package com.daon.commerce.system.support.acceptance

import com.daon.commerce.system.support.AbstractAcceptanceTest
import io.kotest.matchers.shouldBe

class CouponSteps(private val acceptanceTest: AbstractAcceptanceTest) {
    fun createFixedAmountTemplate(
        discount: Long,
        minimumOrderAmount: Long = 0,
        validDays: Int = 30,
    ): Long {
        return acceptanceTest.template(
            value = discount,
            min = minimumOrderAmount,
            validDays = validDays,
        )
    }

    fun issue(
        templateId: Long,
        userId: Long,
    ): Long {
        val response = acceptanceTest.couponApi.asUser(userId).post("/coupon-templates/$templateId/issue")
        response.status shouldBe 200
        return (response.map["userCouponId"] as Number).toLong()
    }

    fun status(
        userId: Long,
        couponId: Long,
    ): String {
        @Suppress("UNCHECKED_CAST")
        val coupons = acceptanceTest.couponApi.asUser(userId).get("/users/me/coupons").body as List<Map<String, Any?>>
        return coupons.single { coupon -> (coupon["userCouponId"] as Number).toLong() == couponId }["status"] as String
    }
}
