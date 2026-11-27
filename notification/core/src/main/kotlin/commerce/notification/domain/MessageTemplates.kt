package commerce.notification.domain

object MessageTemplates {
    /** 모르는 사건은 null: inbox에만 남기고 알림은 안 보냅니다(새 사건 종류가 생겨도 소비가 멈추지 않게). */
    fun of(e: OrderEvent): String? {
        fun num(k: String) = (e.data[k] as? Number)?.toLong() ?: 0
        val id = e.orderId
        return when (e.type) {
            "ORDER_PAID" -> "주문 #$id 결제가 완료됐어요. 결제 금액 ${num("paidAmount")}원"
            "PAYMENT_FAILED" -> "주문 #$id 결제가 실패했어요. 다른 결제 수단으로 다시 시도해 주세요"
            "ORDER_PARTIALLY_CANCELED" -> "주문 #$id 일부가 취소됐어요. 환불 ${num("refundAmount")}원"
            "ORDER_CANCELED" -> "주문 #$id 이 취소됐어요. 환불 ${num("refundAmount")}원"
            "ORDER_EXPIRED" -> "주문 #$id 결제 기한이 지나 주문이 취소됐어요"
            "COUPON_COMPENSATED" -> "주문 #$id 취소로 보상 쿠폰을 드렸어요. ${e.data["expiresAt"]}까지 쓸 수 있어요"
            else -> null
        }
    }
}
