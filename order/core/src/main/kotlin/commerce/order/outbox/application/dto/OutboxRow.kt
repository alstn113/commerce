package commerce.order.outbox.application.dto

import commerce.order.outbox.domain.CouponCommand

/** command가 null이면 payload를 읽지 못한 행(배포 중 모르는 값 등). 그 행만 실패로 닫습니다. */
data class OutboxRow(val id: Long, val orderId: Long, val usageId: String, val command: CouponCommand?, val attempts: Int, val unreadable: String? = null)
