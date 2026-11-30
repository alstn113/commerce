package com.commerce.order.checkout.domain

data class CheckoutItem(
    val skuId: Long,
    val productName: String,
    val optionSummary: String,
    val unitPrice: Long,
    val quantity: Int,
) {
    val lineAmount: Long
        get() {
            return unitPrice * quantity
        }
}
