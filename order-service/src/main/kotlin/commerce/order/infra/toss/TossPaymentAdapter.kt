package commerce.order.infra.toss

import commerce.order.application.PaymentGatewayPort
import commerce.order.domain.PaymentOutcome
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

/**
 * 토스 응답을 사가가 쓰는 세 갈래(PaymentOutcome)로 바꿉니다. 토스 오류 코드를 아는 곳은 여기뿐입니다(문서 59 §6 매핑).
 * - 최종 실패: 돈이 나가지 않았고 같은 orderId로 다시 승인될 수 없음 → 쿠폰 해제
 * - 결과 불명: 그 밖의 오류·타임아웃 → 예약 유지 + 같은 키로 대조
 */
@Component
class TossPaymentAdapter(private val toss: TossPaymentsClient) : PaymentGatewayPort {
    private val log = LoggerFactory.getLogger(javaClass)

    override fun confirm(paymentKey: String, attemptId: String, amount: Long): PaymentOutcome = try {
        ofStatus(toss.confirm(paymentKey, attemptId, amount, idempotencyKey = attemptId).status) ?: PaymentOutcome.UNKNOWN
    } catch (e: TossApiException) {
        if (e.code in FINAL_FAILURE) PaymentOutcome.DECLINED
        else PaymentOutcome.UNKNOWN.also { log.warn("toss confirm {} → treat as unknown", e.message) } // ALREADY_PROCESSED·PROCESSING·PROVIDER_ERROR·5xx
    } catch (e: PgTimeoutException) {
        PaymentOutcome.UNKNOWN
    }

    /** 조회 실패(타임아웃 등)는 예외로 올려 보냅니다: 부르는 쪽이 결과 불명으로 다룹니다. */
    override fun outcomeOf(attemptId: String): PaymentOutcome? = ofStatus(toss.getByOrderId(attemptId)?.status)

    override fun cancel(paymentKey: String, reason: String, amount: Long, idempotencyKey: String) {
        toss.cancel(paymentKey, reason, amount, idempotencyKey)
    }

    companion object {
        val FINAL_FAILURE = setOf("REJECT_CARD_PAYMENT", "NOT_FOUND_PAYMENT_SESSION")

        /** 조회 상태: DONE·취소됨 = 승인됐었음, ABORTED·EXPIRED = 최종 실패, 그 밖(READY·IN_PROGRESS·없음) = 아직 승인 전 */
        fun ofStatus(status: String?): PaymentOutcome? = when (status) {
            "DONE", "CANCELED", "PARTIAL_CANCELED" -> PaymentOutcome.APPROVED
            "ABORTED", "EXPIRED" -> PaymentOutcome.DECLINED
            else -> null
        }
    }
}
