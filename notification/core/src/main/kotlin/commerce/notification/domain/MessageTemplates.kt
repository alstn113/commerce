package commerce.notification.domain

object MessageTemplates {
    fun of(event: OrderEvent): String? {
        val orderId = event.orderId
        return when (event.type) {
            "ORDER_PAID" -> "주문 #$orderId 결제가 완료됐어요. 결제 금액 ${amountOf(event, "paidAmount")}원"
            "PAYMENT_FAILED" -> "주문 #$orderId 결제가 실패했어요. 다른 결제 수단으로 다시 시도해 주세요"
            "ORDER_PARTIALLY_CANCELED" -> "주문 #$orderId 일부가 취소됐어요. 환불 ${amountOf(event, "refundAmount")}원"
            "ORDER_CANCELED" -> "주문 #$orderId 이 취소됐어요. 환불 ${amountOf(event, "refundAmount")}원"
            "ORDER_EXPIRED" -> "주문 #$orderId 결제 기한이 지나 주문이 취소됐어요"
            "COUPON_COMPENSATED" -> "주문 #$orderId 취소로 보상 쿠폰을 드렸어요. ${event.data["expiresAt"]}까지 쓸 수 있어요"
            else -> null
        }
    }

    private fun amountOf(
        event: OrderEvent,
        key: String,
    ): Long {
        return (event.data[key] as? Number)?.toLong() ?: 0
    }
}
