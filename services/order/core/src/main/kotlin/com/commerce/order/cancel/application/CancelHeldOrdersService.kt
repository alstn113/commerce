package com.commerce.order.cancel.application

import com.commerce.order.cancel.application.dto.PgCancelRequest
import com.commerce.order.ordering.application.OrderEventRecorder
import com.commerce.order.ordering.application.OrderRepository
import com.commerce.order.ordering.application.dto.HeldOrder
import com.commerce.order.outbox.domain.ReleaseReason
import com.commerce.order.outbox.domain.event.OrderEvent
import com.commerce.order.payment.application.AttemptReleaseHandler
import com.commerce.order.payment.domain.AttemptStatus
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

@Service
class CancelHeldOrdersService(
    private val orderRepository: OrderRepository,
    private val pgCancelHandler: PgCancelHandler,
    private val attemptReleaseHandler: AttemptReleaseHandler,
    private val orderEventRecorder: OrderEventRecorder,
    private val clock: Clock,
    private val transactionTemplate: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(): Int {
        val heldOrderIds = orderRepository.findHeldIds()
        heldOrderIds.forEach { orderId ->
            try {
                cancelOne(orderId)
            } catch (exception: Exception) {
                log.error("ALERT hold cancel failed order={}", orderId, exception)
            }
        }
        return heldOrderIds.size
    }

    private fun cancelOne(orderId: Long) {
        transactionTemplate.execute {
            val heldOrder = orderRepository.lockHeld(orderId)
            if (heldOrder != null && heldOrder.remainingPaid > 0) {
                recordVoid(heldOrder)
            }
        }
        transactionTemplate.execute {
            val heldOrder = orderRepository.lockHeld(orderId) ?: return@execute
            if (heldOrder.remainingPaid > 0) {
                pgCancelHandler.send(
                    request = recordVoid(heldOrder),
                    heldOrderApprovedAmount = heldOrder.approvedAmount,
                )
            }
            val now = clock.instant()
            val activeUnits = orderRepository.activeItemUnits(orderId)
            orderRepository.restockActiveUnits(orderId)
            orderRepository.cancelItemUnits(
                orderId = orderId,
                units = activeUnits,
                now = now,
            )
            orderRepository.markCanceled(
                orderId = orderId,
                completedAt = now,
                fault = null,
            )
            attemptReleaseHandler.release(
                orderId = orderId,
                attemptId = heldOrder.attemptId,
                usageId = heldOrder.usageId,
                from = setOf(AttemptStatus.APPROVED),
                reason = ReleaseReason.APPROVAL_CANCELED,
            )
            val items = orderEventRecorder.itemsOf(
                orderId = orderId,
                quantities = activeUnits.groupingBy { unit -> unit.productId }.eachCount(),
            )
            orderEventRecorder.record(
                orderId = orderId,
                userId = heldOrder.userId,
                event = OrderEvent.Canceled(
                    refundAmount = heldOrder.remainingPaid,
                    reason = COUPON_CONFIRM_REJECTED,
                    paidAt = heldOrder.approvedAt,
                    items = items,
                ),
            )
        }
    }

    private fun recordVoid(heldOrder: HeldOrder): PgCancelRequest {
        return pgCancelHandler.record(
            key = "void:${heldOrder.attemptId}",
            attemptId = heldOrder.attemptId,
            paymentKey = heldOrder.paymentKey,
            amount = heldOrder.remainingPaid,
            reason = HOLD_CANCEL_REASON,
        )
    }

    companion object {
        const val HOLD_CANCEL_REASON = "쿠폰 확정 실패로 주문 취소"
        const val COUPON_CONFIRM_REJECTED = "COUPON_CONFIRM_REJECTED"
    }
}
