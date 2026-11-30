package com.daon.commerce.coupon.common.domain

data class DiscountPolicy(
    val type: String,
    val value: Long,
    val maxDiscount: Long?,
    val minOrderAmount: Long,
) {
    init {
        require(type in setOf(FIXED, RATE)) { "discountType" }
        require(value > 0 && (type == FIXED || value <= MAX_RATE_PERCENT)) { "discountValue" }
        require(maxDiscount == null || maxDiscount > 0) { "maxDiscount" }
        require(minOrderAmount >= 0) { "minOrderAmount" }
    }

    fun meetsMinimum(amount: Long): Boolean {
        return amount >= minOrderAmount
    }

    fun discountFor(amount: Long): Long {
        val discount =
            if (type == FIXED) {
                value
            } else {
                minOf(amount * value / MAX_RATE_PERCENT, maxDiscount ?: Long.MAX_VALUE)
            }
        return minOf(amount, discount)
    }

    companion object {
        private const val FIXED = "FIXED"
        private const val RATE = "RATE"
        private const val MAX_RATE_PERCENT = 100
    }
}
