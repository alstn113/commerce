package com.daon.commerce.order.cancel.application

import com.daon.commerce.order.cancel.application.dto.CancelOrderCommand
import com.daon.commerce.order.cancel.application.dto.PgCancelRequest
import com.daon.commerce.order.cancel.application.exception.BadCancelQuantityException
import com.daon.commerce.order.cancel.application.exception.NothingToCancelException
import com.daon.commerce.order.cancel.application.exception.OrderNotCancelableException
import com.daon.commerce.order.cancel.domain.service.CancelUnitSelector
import com.daon.commerce.order.ordering.application.OrderEventRecorder
import com.daon.commerce.order.ordering.application.dto.PaidOrder
import com.daon.commerce.order.ordering.application.port.OrderRepository
import com.daon.commerce.order.ordering.domain.OrderUnit
import com.daon.commerce.order.outbox.application.port.CouponOutboxRepository
import com.daon.commerce.order.outbox.domain.CouponCommand
import com.daon.commerce.order.outbox.domain.event.OrderEvent
import com.daon.commerce.order.outbox.domain.event.OrderEventItem
import com.daon.commerce.order.payment.application.port.PaymentAttemptRepository
import com.daon.commerce.order.payment.domain.AttemptStatus
import com.daon.commerce.order.product.application.port.SkuRepository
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
    private val couponOutboxRepository: CouponOutboxRepository,
    private val orderEventRecorder: OrderEventRecorder,
    private val clock: Clock,
    private val transactionTemplate: TransactionTemplate,
) {
    operator fun invoke(command: CancelOrderCommand): Long {
        val reason = command.fault.pgReason
        val plannedUnitIds = checkNotNull(
            transactionTemplate.execute {
                recordCancelRequests(command = command, reason = reason)
            },
        )
        val refund = transactionTemplate.execute {
            sendAndApply(
                command = command,
                reason = reason,
                plannedUnitIds = plannedUnitIds,
            )
        }
        return refund ?: throw OrderNotCancelableException()
    }

    private fun recordCancelRequests(command: CancelOrderCommand, reason: String): Set<Long> {
        val paidOrder = orderRepository.lockPaid(
            orderId = command.orderId,
            userId = command.userId,
        ) ?: throw OrderNotCancelableException()
        val activeUnits = orderRepository.activeUnits(command.orderId)
        val chosenUnits = CancelUnitSelector.select(
            active = activeUnits,
            quantities = command.quantities,
        ) ?: throw BadCancelQuantityException()
        if (chosenUnits.isEmpty()) {
            throw NothingToCancelException()
        }
        chosenUnits
            .filter { unit -> unit.paid > 0 }
            .forEach { unit ->
                recordUnitCancel(
                    unit = unit,
                    paidOrder = paidOrder,
                    reason = reason,
                )
            }
        return chosenUnits.map { unit -> unit.id }.toSet()
    }

    private fun sendAndApply(command: CancelOrderCommand, reason: String, plannedUnitIds: Set<Long>): Long? {
        val paidOrder = orderRepository.lockPaid(
            orderId = command.orderId,
            userId = command.userId,
        ) ?: throw OrderNotCancelableException()
        val activeUnits = orderRepository.activeUnits(command.orderId)
        val chosenUnits = activeUnits.filter { unit -> unit.id in plannedUnitIds }
        if (chosenUnits.size != plannedUnitIds.size) {
            pgCancelHandler.discardUnsent(plannedUnitIds.map { unitId -> cancelKey(unitId) })
            return null
        }
        chosenUnits
            .filter { unit -> unit.paid > 0 }
            .forEach { unit ->
                val request = recordUnitCancel(
                    unit = unit,
                    paidOrder = paidOrder,
                    reason = reason,
                )
                pgCancelHandler.send(request)
            }
        val refund = chosenUnits.sumOf { unit -> unit.paid }
        val now = clock.instant()
        orderRepository.cancelUnits(
            orderId = command.orderId,
            units = chosenUnits,
            now = now,
        )
        restoreStock(chosenUnits)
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

    private fun recordUnitCancel(unit: OrderUnit, paidOrder: PaidOrder, reason: String): PgCancelRequest {
        return pgCancelHandler.record(
            key = cancelKey(unit.id),
            attemptId = paidOrder.attemptId,
            paymentKey = paidOrder.paymentKey,
            amount = unit.paid,
            reason = reason,
        )
    }

    private fun restoreStock(units: List<OrderUnit>) {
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
