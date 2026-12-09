package com.commerce.order.payment.application

import com.commerce.order.ordering.application.OrderRepository
import com.commerce.order.payment.application.dto.ConfirmPaymentCommand
import com.commerce.order.payment.application.dto.PayOutcome
import com.commerce.order.payment.application.dto.PayResult
import com.commerce.order.payment.application.exception.AttemptNotFoundException
import com.commerce.order.payment.application.exception.PgUnavailableException
import com.commerce.order.payment.domain.PaymentOutcome
import com.commerce.order.payment.domain.service.DiscountAllocator
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant

@Service
class ConfirmPaymentService(
    private val orderRepository: OrderRepository,
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val paymentGateway: PaymentGateway,
    private val paymentResultHandler: PaymentResultHandler,
    private val clock: Clock,
    private val transactionTemplate: TransactionTemplate,
) {
    operator fun invoke(command: ConfirmPaymentCommand): PayResult {
        var startedAt = clock.instant()
        val notStarted = transactionTemplate.execute {
            val order = orderRepository.lock(command.orderId, command.userId) ?: throw AttemptNotFoundException()
            startedAt = clock.instant()
            startPaying(command, startedAt, order.reservationDeadline)
        }
        if (notStarted != null) {
            return notStarted
        }
        if (!paymentResultHandler.maySendApproval(command.orderId, command.attemptId)) {
            val result = paymentResultHandler.applyOutcome(command.orderId, command.attemptId, PaymentOutcome.UNKNOWN)
            return resultOf(command, result)
        }
        val outcome = try {
            paymentGateway.confirm(
                paymentKey = command.paymentKey,
                attemptId = command.attemptId,
                amount = command.amount,
            )
        } catch (ignored: PgUnavailableException) {
            val result = paymentResultHandler.notSent(command.orderId, command.attemptId, startedAt)
            return resultOf(command, result)
        }
        val result = paymentResultHandler.applyOutcome(command.orderId, command.attemptId, outcome)
        return resultOf(command, result)
    }

    private fun resultOf(command: ConfirmPaymentCommand, outcome: PayOutcome): PayResult {
        return PayResult(
            outcome = outcome,
            attemptId = command.attemptId,
            amount = command.amount.takeIf { outcome == PayOutcome.PAID },
        )
    }

    private fun startPaying(command: ConfirmPaymentCommand, now: Instant, reservationDeadline: Instant): PayResult? {
        val attempt = paymentAttemptRepository.lock(command.attemptId)
        if (attempt == null || attempt.orderId != command.orderId) {
            throw AttemptNotFoundException()
        }
        if (!attempt.isReady) {
            return PayResult(
                outcome = PayOutcome.ATTEMPT_NOT_READY,
                attemptId = command.attemptId,
            )
        }
        if (!attempt.amountMatches(command.amount)) {
            return PayResult(
                outcome = PayOutcome.AMOUNT_TAMPERED,
                attemptId = command.attemptId,
            )
        }
        if (!now.isBefore(reservationDeadline)) {
            return PayResult(outcome = PayOutcome.ORDER_EXPIRED, attemptId = command.attemptId)
        }
        val started = orderRepository.startPaying(
            orderId = command.orderId,
            attemptId = command.attemptId,
            discount = attempt.discount,
            now = now,
        )
        if (!started) {
            return PayResult(
                outcome = PayOutcome.ORDER_EXPIRED,
                attemptId = command.attemptId,
            )
        }
        paymentAttemptRepository.startPaying(
            id = command.attemptId,
            paymentKey = command.paymentKey,
            now = now,
        )
        val units = orderRepository.itemUnits(command.orderId)
        val discounts = DiscountAllocator.allocate(
            prices = units.map { unit -> unit.price },
            discount = attempt.discount,
        )
        orderRepository.applyDiscounts(units.indices.associate { index -> units[index].id to discounts[index] })
        return null
    }
}
