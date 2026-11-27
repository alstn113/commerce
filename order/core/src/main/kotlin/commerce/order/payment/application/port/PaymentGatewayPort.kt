package commerce.order.payment.application.port

import commerce.order.payment.domain.PaymentOutcome
import commerce.order.payment.domain.PgPayment
import commerce.order.payment.domain.PgSettlement
import commerce.order.payment.domain.PgTransaction
import java.time.Instant
import java.time.LocalDate

interface PaymentGatewayPort {
    /** 승인 요청(멱등키 = attemptId). */
    fun confirm(paymentKey: String, attemptId: String, amount: Long): PaymentOutcome
    /** 결론이 났으면 APPROVED/DECLINED, 아직 승인 전이면 null(같은 키로 다시 보낼 수 있음). 조회 실패는 예외. */
    fun outcomeOf(attemptId: String): PaymentOutcome?
    /** 같은 idempotencyKey면 한 번만 취소. 실패는 예외. */
    fun cancel(paymentKey: String, reason: String, amount: Long, idempotencyKey: String)

    // ---- 대사 ----
    /** 결제 한 건의 누적 상태. 없으면 null. */
    fun snapshot(attemptId: String): PgPayment?
    /** 구간의 거래를 **빠짐없이**(토스는 페이지를 끝까지 넘겨서). 거래 대사가 이 목록으로 조회를 건너뛰므로, 잘린 목록은 불일치를 숨깁니다. */
    fun transactions(from: Instant, to: Instant): List<PgTransaction>
    fun settlements(soldDate: LocalDate): List<PgSettlement>
}
