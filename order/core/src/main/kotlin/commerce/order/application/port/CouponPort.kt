package commerce.order.application.port

import commerce.order.domain.CouponCommand
import commerce.order.domain.CouponReply
import commerce.order.domain.ReserveResult

// 바깥 시스템 포트(쿠폰 서비스·PG·메시지 브로커). 저장소 포트는 영역별 *Ports.kt에 있습니다.
interface CouponPort {
    fun reserve(userCouponId: Long, orderId: Long, attemptId: String, userId: Long, finalOrderAmount: Long): ReserveResult
    fun send(usageId: String, command: CouponCommand): CouponReply
}
