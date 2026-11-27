package commerce.order.payment.infra.toss.dto

import java.time.Instant

/** 거래 하나. status: DONE(승인) / CANCELED·PARTIAL_CANCELED(취소). amount는 그 거래의 금액(양수). */
data class TossTransaction(val transactionKey: String, val paymentKey: String, val orderId: String, val status: String, val amount: Long, val transactionAt: Instant)
