package commerce.order.order.domain

import java.time.Instant

/** 주문 한 건(잠근 행). 상태 전이 자체는 저장소의 조건부 변경이 심판하고, 여기서는 이 행만 보고 정할 수 있는 판정을 합니다. */
data class Order(val id: Long, val userId: Long, val status: OrderStatus, val total: Long, val payDeadline: Instant) {
    val isPayable get() = status == OrderStatus.PENDING

    /** 결제 기한이 지났나(기한 시각 그 자체도 지난 것으로 봅니다). */
    fun isExpiredAt(now: Instant) = !payDeadline.isAfter(now)
}
