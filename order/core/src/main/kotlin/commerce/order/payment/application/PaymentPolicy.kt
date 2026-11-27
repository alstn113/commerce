package commerce.order.payment.application

import java.time.Duration

/** 시간 정책(51 §5 예시: 결제 제한 15분). config가 설정 값으로 만듭니다. */
data class PaymentPolicy(val payLimit: Duration, val reconcileAfter: Duration, val manualReviewAfter: Duration)
