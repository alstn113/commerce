package commerce.notification.domain

import java.time.Instant

/** 주문 서비스가 order-events에 싣는 사건. eventId가 중복 제거의 기준입니다. */
data class OrderEvent(
    val eventId: String, val type: String, val orderId: Long, val userId: Long, val occurredAt: Instant, val data: Map<String, Any?>,
)
