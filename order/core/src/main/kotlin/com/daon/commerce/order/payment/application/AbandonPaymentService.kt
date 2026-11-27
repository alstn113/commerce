package com.daon.commerce.order.payment.application

import com.daon.commerce.order.ordering.application.port.OrderRepository
import com.daon.commerce.order.outbox.domain.ReleaseReason
import com.daon.commerce.order.payment.application.dto.AbandonPaymentCommand
import com.daon.commerce.order.payment.application.exception.AttemptNotFoundException
import com.daon.commerce.order.payment.application.port.PaymentAttemptRepository
import com.daon.commerce.order.payment.domain.AttemptStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate

@Service
class AbandonPaymentService(
    private val paymentAttemptRepository: PaymentAttemptRepository,
    private val orderRepository: OrderRepository,
    private val attemptReleaseHandler: AttemptReleaseHandler,
    private val transactionTemplate: TransactionTemplate,
) {
    operator fun invoke(command: AbandonPaymentCommand) {
        transactionTemplate.execute {
            orderRepository.lock(
                orderId = command.orderId,
                userId = command.userId,
            ) ?: throw AttemptNotFoundException()
            val attempt = paymentAttemptRepository.find(command.attemptId)
            if (attempt == null || attempt.orderId != command.orderId) {
                throw AttemptNotFoundException()
            }
            attemptReleaseHandler.release(
                orderId = command.orderId,
                attemptId = command.attemptId,
                usageId = attempt.usageId,
                from = setOf(AttemptStatus.READY),
                reason = ReleaseReason.PAYMENT_FAILED,
            )
        }
    }
}
