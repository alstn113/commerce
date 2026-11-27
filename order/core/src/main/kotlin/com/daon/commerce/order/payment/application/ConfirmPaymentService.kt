package com.daon.commerce.order.payment.application

import com.daon.commerce.order.ordering.application.port.OrderRepository
import com.daon.commerce.order.payment.application.dto.ConfirmPaymentCommand
import com.daon.commerce.order.payment.application.dto.PayOutcome
import com.daon.commerce.order.payment.application.dto.PayResult
import com.daon.commerce.order.payment.application.exception.AttemptNotFoundException
import com.daon.commerce.order.payment.application.exception.PgUnavailableException
import com.daon.commerce.order.payment.application.port.PaymentAttemptRepository
import com.daon.commerce.order.payment.application.port.PaymentGatewayPort
import com.daon.commerce.order.payment.domain.AttemptStatus
import com.daon.commerce.order.payment.domain.PaymentOutcome
import com.daon.commerce.order.payment.domain.service.DiscountAllocator
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Instant

@Service
class ConfirmPaymentService(
    private val orderRepository: OrderRepository,
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val paymentGatewayPort: PaymentGatewayPort,
    private val paymentResultHandler: PaymentResultHandler,
    private val clock: Clock,
    private val transactionTemplate: TransactionTemplate,
) {
    operator fun invoke(command: ConfirmPaymentCommand): PayResult {
        val startedAt = clock.instant()
        val notStarted = transactionTemplate.execute {
            startPaying(
                command = command,
                now = startedAt,
            )
        }
        if (notStarted != null) {
            return notStarted
        }
        val outcome = try {
            paymentGatewayPort.confirm(
                paymentKey = command.paymentKey,
                attemptId = command.attemptId,
                amount = command.amount,
            )
        } catch (exception: PgUnavailableException) {
            paymentResultHandler.notSent(
                orderId = command.orderId,
                attemptId = command.attemptId,
                startedAt = startedAt,
            )
            return PayResult(
                outcome = PayOutcome.PG_UNAVAILABLE,
                attemptId = command.attemptId,
            )
        }
        if (outcome == PaymentOutcome.UNKNOWN) {
            paymentAttemptRepository.move(
                id = command.attemptId,
                from = setOf(AttemptStatus.PAYING),
                to = AttemptStatus.UNKNOWN,
                now = clock.instant(),
            )
            return PayResult(
                outcome = PayOutcome.PAYMENT_UNKNOWN,
                attemptId = command.attemptId,
            )
        }
        paymentResultHandler.apply(
            orderId = command.orderId,
            attemptId = command.attemptId,
            outcome = outcome,
        )
        if (outcome == PaymentOutcome.APPROVED) {
            return PayResult(
                outcome = PayOutcome.PAID,
                attemptId = command.attemptId,
                amount = command.amount,
            )
        }
        return PayResult(
            outcome = PayOutcome.CARD_DECLINED,
            attemptId = command.attemptId,
        )
    }

    private fun startPaying(
        command: ConfirmPaymentCommand,
        now: Instant,
    ): PayResult? {
        orderRepository.lock(
            orderId = command.orderId,
            userId = command.userId,
        ) ?: throw AttemptNotFoundException()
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
        val units = orderRepository.units(command.orderId)
        val discounts = DiscountAllocator.allocate(
            prices = units.map { unit -> unit.price },
            discount = attempt.discount,
        )
        orderRepository.applyDiscounts(units.indices.associate { index -> units[index].id to discounts[index] })
        return null
    }
}
