package commerce.order.reconciliation.application

import commerce.order.payment.application.PaymentPolicy
import commerce.order.payment.application.PaymentResultHandler
import commerce.order.payment.application.port.PaymentAttemptRepository
import commerce.order.payment.application.port.PaymentGatewayPort
import commerce.order.payment.domain.AttemptStatus
import commerce.order.payment.domain.PaymentOutcome
import commerce.order.reconciliation.application.dto.StuckAttempt
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Instant

/** PAYING/UNKNOWN에 오래 머문 시도를 같은 attemptId로 PG에 대조합니다(51 §4-2). */
@Service
class ReconcilePaymentsService(
    private val attempts: PaymentAttemptRepository,
    private val pg: PaymentGatewayPort,
    private val results: PaymentResultHandler,
    private val policy: PaymentPolicy,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(): Int {
        val now = clock.instant()
        val stuck = attempts.stuck(now.minus(policy.reconcileAfter))
        stuck.forEach { s ->
            runCatching { reconcileOne(s, now) }.onFailure {
                log.warn("reconcile {} failed, next round", s.id, it)
                // 결과 반영이 계속 실패해도 30분이 지나면 사람에게(결론 대기로 영원히 남지 않게).
                if (!s.createdAt.isAfter(now.minus(policy.manualReviewAfter)) &&
                    runCatching { attempts.move(s.id, setOf(AttemptStatus.PAYING, AttemptStatus.UNKNOWN), AttemptStatus.MANUAL_REVIEW, clock.instant()) }.getOrDefault(false)) {
                    log.error("ALERT attempt {} could not be applied for 30m, handed to manual review", s.id)
                } else {
                    // 실패한 건도 뒤로 미룹니다(그 건의 시각으로): 안 미루면 같은 가장 오래된 200건이 매번 다시 집혀 뒤의 건을 막습니다.
                    runCatching { attempts.touch(s.id, clock.instant()) }.onFailure { e -> log.warn("reconcile {} could not be pushed back", s.id, e) }
                }
            }
        }
        return stuck.size
    }

    private fun reconcileOne(s: StuckAttempt, now: Instant) {
        // 결론이 났으면 그대로. 아직 승인 전이면 같은 멱등키로 승인을 다시 보냅니다:
        // 이미 처리됐으면 첫 응답이 오고, 인증 후 10분이 지났으면 만료로 끝납니다. 조회조차 안 되면 결과 불명.
        val outcome = runCatching { pg.outcomeOf(s.id) ?: pg.confirm(s.paymentKey, s.id, s.amount) }.getOrDefault(PaymentOutcome.UNKNOWN)
        if (outcome == PaymentOutcome.UNKNOWN) {
            attempts.touch(s.id, now) // 오래된 200건만 계속 돌지 않게 뒤로 보냄(사람 확인 시각은 created_at 기준이라 그대로)
            if (!s.createdAt.isAfter(now.minus(policy.manualReviewAfter)) &&
                attempts.move(s.id, setOf(AttemptStatus.PAYING, AttemptStatus.UNKNOWN), AttemptStatus.MANUAL_REVIEW, now)) {
                log.error("ALERT attempt {} unresolved, handed to manual review (coupon stays RESERVED)", s.id)
            }
            return
        }
        results.apply(s.id, outcome)
    }
}
