package com.commerce.order.reconciliation.application

import com.commerce.order.cancel.application.PgCancelHandler
import com.commerce.order.cancel.application.PgCancelRequestRepository
import com.commerce.order.cancel.application.dto.PgCancelRequest
import com.commerce.order.ordering.application.OrderRepository
import com.commerce.order.ordering.domain.OrderStatus
import com.commerce.order.payment.application.ExpiredOrderPaymentRecoveryRepository
import com.commerce.order.payment.application.PaymentAttemptRepository
import com.commerce.order.payment.application.PaymentGateway
import com.commerce.order.payment.application.dto.ExpiredOrderPaymentRecovery
import com.commerce.order.payment.domain.PgPayment
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

@Service
class ReconcileExpiredOrderPaymentsService(
    private val expiredOrderPaymentRecoveryRepository: ExpiredOrderPaymentRecoveryRepository,
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val orderRepository: OrderRepository,
    private val pgCancelRequestRepository: PgCancelRequestRepository,
    private val paymentGateway: PaymentGateway,
    private val pgCancelHandler: PgCancelHandler,
    private val clock: Clock,
    private val transactionTemplate: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(): Int {
        val due = expiredOrderPaymentRecoveryRepository.findDue(clock.instant(), BATCH_SIZE)
        due.forEach { recovery ->
            try {
                reconcile(recovery)
            } catch (exception: Exception) {
                log.warn(
                    "reconcile payment attempt {} for expired order failed, will retry",
                    recovery.attemptId,
                    exception,
                )
            }
        }
        return due.size
    }

    private fun reconcile(recovery: ExpiredOrderPaymentRecovery) {
        val attemptId = recovery.attemptId
        val now = clock.instant()
        val leaseUntil = now.plus(CLAIM_LEASE).truncatedTo(ChronoUnit.MICROS)
        if (!expiredOrderPaymentRecoveryRepository.claim(recovery, now, leaseUntil)) {
            return
        }
        val payment = paymentGateway.snapshot(attemptId)
        if (payment == null) {
            deferMissing(recovery, leaseUntil)
            return
        }
        val attempt = checkNotNull(paymentAttemptRepository.find(attemptId))
        check(
            payment.paymentKey == paymentAttemptRepository.findPaymentKey(attemptId) &&
                payment.totalAmount == attempt.amount,
        ) {
            "종료 주문의 PG 결제 키 또는 금액이 내부 시도와 다릅니다. 시도 ID $attemptId"
        }
        val request = transactionTemplate.execute {
            val order = checkNotNull(orderRepository.lock(recovery.orderId))
            check(order.status == OrderStatus.EXPIRED && order.activeAttemptId == attemptId)
            decide(attemptId, payment, leaseUntil)
        }
        if (request != null) {
            pgCancelHandler.send(request)
        }
    }

    private fun deferMissing(recovery: ExpiredOrderPaymentRecovery, leaseUntil: Instant) {
        val misses = minOf(recovery.missingChecks + 1, MANUAL_REVIEW_THRESHOLD)
        val delay = when {
            misses >= MANUAL_REVIEW_THRESHOLD -> Duration.ofHours(1)
            misses >= 3 -> Duration.ofMinutes(10)
            else -> CLAIM_LEASE
        }
        val saved = expiredOrderPaymentRecoveryRepository.deferMissing(
            recovery.attemptId,
            leaseUntil,
            clock.instant().plus(delay),
            misses,
        )
        if (saved && misses == MANUAL_REVIEW_THRESHOLD && recovery.missingChecks < misses) {
            log.error("ALERT 종료 주문의 PG 거래를 찾을 수 없어 수동 확인이 필요합니다. attempt={}", recovery.attemptId)
        }
    }

    private fun decide(attemptId: String, payment: PgPayment, leaseUntil: Instant): PgCancelRequest? {
        if (payment.status == PgPayment.Status.DECLINED) {
            val recovery = checkNotNull(expiredOrderPaymentRecoveryRepository.find(attemptId))
            check(recovery.approvedAt == null) {
                "승인을 확인했던 결제 시도 ${attemptId}가 PG에서 실패 상태입니다."
            }
            expiredOrderPaymentRecoveryRepository.complete(attemptId)
            return null
        }
        if (!payment.wasApproved) {
            return null
        }
        val now = clock.instant()
        val balance = payment.totalAmount - payment.canceledAmount
        val key = "void:$attemptId"
        check(balance in 0..payment.totalAmount)
        if (!expiredOrderPaymentRecoveryRepository.recordBalance(attemptId, leaseUntil, balance, now)) {
            return null
        }
        expiredOrderPaymentRecoveryRepository.recordApproval(attemptId, now, expedite = false)
        if (balance == 0L) {
            check(payment.status == PgPayment.Status.CANCELED)
            pgCancelRequestRepository.markDone(key, now)
            expiredOrderPaymentRecoveryRepository.complete(attemptId)
            return null
        }
        val request = pgCancelHandler.record(
            key = key,
            attemptId = attemptId,
            paymentKey = payment.paymentKey,
            amount = balance,
            reason = PgCancelHandler.NET_CANCEL_REASON,
        )
        if (request.amount != balance || request.paymentKey != payment.paymentKey) {
            log.error(
                "ALERT 종료 주문의 취소 요청과 PG 조회 결과를 대조해야 합니다. attempt={} requested={} balance={}",
                attemptId,
                request.amount,
                balance,
            )
            return null
        }
        return request
    }

    companion object {
        private const val MANUAL_REVIEW_THRESHOLD = 6
        private const val BATCH_SIZE = 10
        private val CLAIM_LEASE = Duration.ofSeconds(90)
    }
}
