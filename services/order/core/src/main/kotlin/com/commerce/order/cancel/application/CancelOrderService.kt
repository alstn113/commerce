package com.commerce.order.cancel.application

import com.commerce.order.cancel.application.dto.CancelOrderCommand
import com.commerce.order.cancel.application.dto.OrderCancelRequest
import com.commerce.order.cancel.application.dto.PgCancelRequest
import com.commerce.order.cancel.application.exception.IdempotencyKeyReusedException
import com.commerce.order.cancel.application.exception.InvalidCancelQuantityException
import com.commerce.order.cancel.application.exception.NothingToCancelException
import com.commerce.order.cancel.application.exception.OrderNotCancelableException
import com.commerce.order.cancel.domain.service.CancelUnitSelector
import com.commerce.order.ordering.application.OrderEventRecorder
import com.commerce.order.ordering.application.OrderRepository
import com.commerce.order.ordering.application.dto.PaidOrder
import com.commerce.order.ordering.domain.OrderItemUnit
import com.commerce.order.outbox.application.CouponOutboxRepository
import com.commerce.order.outbox.domain.CouponCommand
import com.commerce.order.outbox.domain.event.OrderEvent
import com.commerce.order.outbox.domain.event.OrderEventItem
import com.commerce.order.payment.application.PaymentAttemptRepository
import com.commerce.order.payment.domain.AttemptStatus
import com.commerce.order.product.application.SkuRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant

@Service
class CancelOrderService(
    private val orderRepository: OrderRepository,
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val skuRepository: SkuRepository,
    private val pgCancelHandler: PgCancelHandler,
    private val orderCancelRequestRepository: OrderCancelRequestRepository,
    private val couponOutboxRepository: CouponOutboxRepository,
    private val orderEventRecorder: OrderEventRecorder,
    private val clock: Clock,
    private val transactionTemplate: TransactionTemplate,
) {
    operator fun invoke(command: CancelOrderCommand): Long {
        val reason = command.fault.pgReason
        val request = checkNotNull(
            transactionTemplate.execute {
                recordCancellationPlan(command = command, reason = reason)
            },
        )
        val refund = request.refundAmount ?: transactionTemplate.execute {
            refundAndRecordCancellation(
                command = command,
                reason = reason,
                plannedUnitIds = request.unitIds.toSet(),
            )
        }
        return refund ?: throw OrderNotCancelableException()
    }

    private fun recordCancellationPlan(command: CancelOrderCommand, reason: String): OrderCancelRequest {
        val paidOrder = orderRepository.lockPaid(
            orderId = command.orderId,
            userId = command.userId,
        )
        // 주문 행 잠금이 같은 키의 동시 요청을 직렬화하므로 잠근 뒤 조회하면 유일 제약에 부딪히지 않는다
        val existing = orderCancelRequestRepository.find(
            orderId = command.orderId,
            userId = command.userId,
            idempotencyKey = command.idempotencyKey,
        )
        val fingerprint = CancelRequestFingerprinter.fingerprint(command.quantities)
        if (existing != null) {
            if (existing.fingerprint != fingerprint) {
                throw IdempotencyKeyReusedException()
            }
            return existing
        }
        if (paidOrder == null) {
            throw OrderNotCancelableException()
        }
        val activeUnits = orderRepository.activeItemUnits(command.orderId)
        val chosenUnits = CancelUnitSelector.select(
            active = activeUnits,
            quantities = command.quantities,
        ) ?: throw InvalidCancelQuantityException()
        if (chosenUnits.isEmpty()) {
            throw NothingToCancelException()
        }
        chosenUnits
            .filter { unit -> unit.amountAfterDiscount > 0 }
            .forEach { unit ->
                recordUnitCancel(
                    unit = unit,
                    paidOrder = paidOrder,
                    reason = reason,
                )
            }
        val request = OrderCancelRequest(
            orderId = command.orderId,
            userId = command.userId,
            idempotencyKey = command.idempotencyKey,
            fingerprint = fingerprint,
            unitIds = chosenUnits.map { unit -> unit.id },
            refundAmount = null,
        )
        orderCancelRequestRepository.record(
            request = request,
            now = clock.instant(),
        )
        return request
    }

    private fun refundAndRecordCancellation(
        command: CancelOrderCommand,
        reason: String,
        plannedUnitIds: Set<Long>,
    ): Long? {
        val paidOrder = orderRepository.lockPaid(
            orderId = command.orderId,
            userId = command.userId,
        )
        // 같은 키의 다른 요청이 첫 트랜잭션과 이 트랜잭션 사이에 이미 끝냈을 수 있어 잠근 뒤 다시 본다
        completedRefundOf(command)?.let { completedRefund -> return completedRefund }
        if (paidOrder == null) {
            throw OrderNotCancelableException()
        }
        val activeUnits = orderRepository.activeItemUnits(command.orderId)
        val chosenUnits = activeUnits.filter { unit -> unit.id in plannedUnitIds }
        if (chosenUnits.size != plannedUnitIds.size) {
            pgCancelHandler.discardUnsent(plannedUnitIds.map { unitId -> cancelKey(unitId) })
            return null
        }
        sendUnitCancels(
            units = chosenUnits,
            paidOrder = paidOrder,
            reason = reason,
        )
        val refund = chosenUnits.sumOf { unit -> unit.amountAfterDiscount }
        val now = clock.instant()
        applyUnitCancels(
            command = command,
            units = chosenUnits,
            refund = refund,
            now = now,
        )
        val canceledQuantities = chosenUnits
            .groupingBy { unit -> unit.productId }
            .eachCount()
            .toSortedMap()
        val items = orderEventRecorder.itemsOf(
            orderId = command.orderId,
            quantities = canceledQuantities,
        )
        if (chosenUnits.size == activeUnits.size) {
            completeCancel(
                command = command,
                paidOrder = paidOrder,
                refund = refund,
                now = now,
                items = items,
            )
        } else {
            orderEventRecorder.record(
                orderId = command.orderId,
                userId = command.userId,
                event = OrderEvent.PartiallyCanceled(
                    refundAmount = refund,
                    canceledUnits = chosenUnits.size,
                    paidAt = paidOrder.approvedAt,
                    items = items,
                ),
            )
        }
        return refund
    }

    private fun completedRefundOf(command: CancelOrderCommand): Long? {
        val request = orderCancelRequestRepository.find(
            orderId = command.orderId,
            userId = command.userId,
            idempotencyKey = command.idempotencyKey,
        )
        return request?.refundAmount
    }

    private fun sendUnitCancels(units: List<OrderItemUnit>, paidOrder: PaidOrder, reason: String) {
        units
            .filter { unit -> unit.amountAfterDiscount > 0 }
            .forEach { unit ->
                val request = recordUnitCancel(
                    unit = unit,
                    paidOrder = paidOrder,
                    reason = reason,
                )
                pgCancelHandler.send(request)
            }
    }

    private fun applyUnitCancels(
        command: CancelOrderCommand,
        units: List<OrderItemUnit>,
        refund: Long,
        now: Instant,
    ) {
        orderRepository.cancelItemUnits(
            orderId = command.orderId,
            units = units,
            now = now,
        )
        orderCancelRequestRepository.complete(
            orderId = command.orderId,
            idempotencyKey = command.idempotencyKey,
            refundAmount = refund,
        )
        restoreStock(units)
    }

    private fun completeCancel(
        command: CancelOrderCommand,
        paidOrder: PaidOrder,
        refund: Long,
        now: Instant,
        items: List<OrderEventItem>?,
    ) {
        orderRepository.markCanceled(
            orderId = command.orderId,
            completedAt = now,
            fault = command.fault,
        )
        paymentAttemptRepository.move(
            id = paidOrder.attemptId,
            from = setOf(AttemptStatus.APPROVED),
            to = AttemptStatus.CANCELED,
            now = now,
        )
        val usageId = paidOrder.usageId
        if (usageId != null) {
            couponOutboxRepository.enqueue(
                orderId = command.orderId,
                usageId = usageId,
                command = CouponCommand.Restore(cancelCompletedAt = now, fault = command.fault),
                now = now,
            )
        }
        orderEventRecorder.record(
            orderId = command.orderId,
            userId = command.userId,
            event = OrderEvent.Canceled(
                refundAmount = refund,
                reason = command.fault.name,
                paidAt = paidOrder.approvedAt,
                items = items,
            ),
        )
    }

    private fun recordUnitCancel(unit: OrderItemUnit, paidOrder: PaidOrder, reason: String): PgCancelRequest {
        return pgCancelHandler.record(
            key = cancelKey(unit.id),
            attemptId = paidOrder.attemptId,
            paymentKey = paidOrder.paymentKey,
            amount = unit.amountAfterDiscount,
            reason = reason,
        )
    }

    private fun restoreStock(units: List<OrderItemUnit>) {
        units
            .groupingBy { unit -> unit.skuId }
            .eachCount()
            .toSortedMap()
            .forEach { (skuId, quantity) ->
                skuRepository.increaseStock(
                    skuId = skuId,
                    quantity = quantity,
                )
            }
    }

    private fun cancelKey(unitId: Long): String {
        return "cancel:$unitId"
    }
}
