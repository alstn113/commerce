package commerce.order.payment.domain

/** PG가 내린 결론. 애매하면 UNKNOWN(예약 유지 + 같은 키로 대조)이 안전한 쪽입니다. */
enum class PaymentOutcome { APPROVED, DECLINED, UNKNOWN }
