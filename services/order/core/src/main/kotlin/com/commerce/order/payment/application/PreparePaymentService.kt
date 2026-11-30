package com.commerce.order.payment.application

import com.commerce.order.payment.application.dto.PayResult
import com.commerce.order.payment.application.dto.PreparePaymentCommand
import org.springframework.stereotype.Service

@Service
class PreparePaymentService(private val paymentPreparationHandler: PaymentPreparationHandler) {
    operator fun invoke(command: PreparePaymentCommand): PayResult {
        return paymentPreparationHandler.prepare(command)
    }
}
