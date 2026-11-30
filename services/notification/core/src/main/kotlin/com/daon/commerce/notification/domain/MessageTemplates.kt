package com.daon.commerce.notification.domain

object MessageTemplates {
    fun of(event: OrderEvent): String? {
        val orderId = event.orderId
        return when (val detail = event.detail) {
            is OrderEventDetail.Paid -> "주문 #$orderId 결제가 완료됐어요. 결제 금액 ${detail.paidAmount}원"

            OrderEventDetail.PaymentFailed -> "주문 #$orderId 결제가 실패했어요. 다른 결제 수단으로 다시 시도해 주세요"

            is OrderEventDetail.PartiallyCanceled -> "주문 #$orderId 일부가 취소됐어요. 환불 ${detail.refundAmount}원"

            is OrderEventDetail.Canceled -> "주문 #$orderId 이 취소됐어요. 환불 ${detail.refundAmount}원"

            OrderEventDetail.Expired -> "주문 #$orderId 결제 기한이 지나 주문이 취소됐어요"

            is OrderEventDetail.CouponCompensated ->
                "주문 #$orderId 취소로 보상 쿠폰을 드렸어요. ${detail.expiresAt}까지 쓸 수 있어요"

            null -> null
        }
    }
}
