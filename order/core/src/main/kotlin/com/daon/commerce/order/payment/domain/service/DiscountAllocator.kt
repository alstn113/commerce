package com.daon.commerce.order.payment.domain.service

object DiscountAllocator {
    fun allocate(
        prices: List<Long>,
        discount: Long,
    ): List<Long> {
        val total = prices.sum()
        require(discount in 0..total) { "discount $discount > total $total" }
        if (discount == 0L) {
            return prices.map { 0L }
        }
        val allocated = prices.map { price -> price * discount / total }.toMutableList()
        val remainders = prices.map { price -> price * discount % total }
        var left = discount - allocated.sum()
        prices.indices
            .sortedWith(compareByDescending<Int> { index -> remainders[index] }.thenBy { index -> index })
            .forEach { index ->
                if (left > 0 && remainders[index] > 0) {
                    allocated[index]++
                    left--
                }
            }
        check(left == 0L)
        return allocated
    }
}
