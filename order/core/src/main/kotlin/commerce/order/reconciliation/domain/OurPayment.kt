package commerce.order.reconciliation.domain

import commerce.order.payment.domain.AttemptStatus
import java.time.Instant

/** 우리 장부의 결제 시도 한 건. approvedAt이 있으면 "우리가 승인을 기록함". */
data class OurPayment(val attemptId: String, val status: AttemptStatus, val approvedAt: Instant?, val amount: Long?, val canceledAmount: Long)
