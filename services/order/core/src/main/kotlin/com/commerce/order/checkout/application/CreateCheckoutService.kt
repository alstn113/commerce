package com.commerce.order.checkout.application

import com.commerce.order.cart.application.CartRepository
import com.commerce.order.cart.application.exception.CartLimitExceededException
import com.commerce.order.cart.domain.CartLimits
import com.commerce.order.checkout.application.dto.CheckoutResult
import com.commerce.order.checkout.application.dto.CreateCheckoutCommand
import com.commerce.order.checkout.domain.Checkout
import com.commerce.order.checkout.domain.CheckoutItem
import com.commerce.order.checkout.domain.CheckoutStatus
import com.commerce.order.ordering.application.exception.CartEmptyException
import com.commerce.order.ordering.application.exception.SelectedItemNotInCartException
import com.commerce.order.product.application.exception.SkuUnavailableException
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class CreateCheckoutService(
    private val cartRepository: CartRepository,
    private val checkoutRepository: CheckoutRepository,
    private val checkoutViewHandler: CheckoutViewHandler,
    private val checkoutPolicy: CheckoutPolicy,
    private val clock: Clock,
) {
    operator fun invoke(command: CreateCheckoutCommand): CheckoutResult {
        if (command.skuIds.isEmpty()) {
            throw CartEmptyException()
        }
        val selectedLines = cartRepository
            .lines(command.userId)
            .filter { line -> line.skuId in command.skuIds }
        if (selectedLines.size != command.skuIds.size) {
            throw SelectedItemNotInCartException()
        }
        if (!CartLimits.isWithin(selectedLines.map { line -> line.quantity })) {
            throw CartLimitExceededException()
        }
        // 왜: 재고는 이 사용자의 PENDING 주문이 쥔 수량이 결제하기에서 대체되며 돌아오므로 결제하기가 정한다
        if (selectedLines.any { line -> !line.onSale }) {
            throw SkuUnavailableException()
        }
        val items = selectedLines.map { line ->
            CheckoutItem(
                skuId = line.skuId,
                productName = line.name,
                optionSummary = line.optionSummary,
                unitPrice = line.price,
                quantity = line.quantity,
            )
        }
        val now = clock.instant()
        val expiresAt = now.plus(checkoutPolicy.ttl)
        val checkoutId = checkoutRepository.insert(
            userId = command.userId,
            items = items,
            expiresAt = expiresAt,
            now = now,
        )
        val checkout = Checkout(
            id = checkoutId,
            userId = command.userId,
            status = CheckoutStatus.OPEN,
            items = items,
            userCouponId = null,
            discountAmount = 0,
            expiresAt = expiresAt,
            orderId = null,
        )
        return checkoutViewHandler.view(checkout, checkoutViewHandler.calculate(checkout))
    }
}
