package commerce.order.cancel.presentation.api.dto

/** 귀책은 받지 않습니다: 고객이 SELLER를 고르면 만료 쿠폰 대신 보상 쿠폰이 나갑니다. 판매자 귀책 취소는 운영 API 자리. */
data class CancelOrderRequest(val quantities: Map<Long, Int>? = null)
