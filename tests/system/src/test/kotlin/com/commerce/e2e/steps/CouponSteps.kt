package com.commerce.e2e.steps

import io.kotest.matchers.shouldBe

class CouponSteps {
    fun createFixedAmountTemplate(admin: Account, discount: Long): Long {
        val response = admin.api.post(
            path = "/api/v1/coupon-templates",
            body = mapOf(
                "name" to "e2e",
                "discountType" to "FIXED",
                "discountValue" to discount,
                "minOrderAmount" to 0,
                "maxIssueCount" to 100,
                "validDays" to 30,
            ),
        )
        response.status shouldBe 200
        return (response.map["templateId"] as Number).toLong()
    }

    fun issue(account: Account, templateId: Long): Long {
        val response = account.api.post("/api/v1/coupon-templates/$templateId/issue")
        response.status shouldBe 200
        return (response.map["userCouponId"] as Number).toLong()
    }

    fun status(account: Account, couponId: Long): String {
        val response = account.api.get("/api/v1/users/me/coupons")
        response.status shouldBe 200
        @Suppress("UNCHECKED_CAST")
        val coupons = response.body as List<Map<String, Any?>>
        return coupons.single { coupon -> (coupon["userCouponId"] as Number).toLong() == couponId }["status"] as String
    }
}
