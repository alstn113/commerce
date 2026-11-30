package com.commerce.order.checkout.application

import com.commerce.order.checkout.application.dto.CheckoutQuery
import com.commerce.order.checkout.application.dto.CheckoutResult
import com.commerce.order.checkout.application.exception.CheckoutNotFoundException
import org.springframework.stereotype.Service

@Service
class GetCheckoutService(
    private val checkoutRepository: CheckoutRepository,
    private val checkoutViewHandler: CheckoutViewHandler,
) {
    operator fun invoke(query: CheckoutQuery): CheckoutResult {
        val checkout = checkoutRepository.find(
            checkoutId = query.checkoutId,
            userId = query.userId,
        ) ?: throw CheckoutNotFoundException()
        return checkoutViewHandler.view(checkout, checkoutViewHandler.calculate(checkout))
    }
}
