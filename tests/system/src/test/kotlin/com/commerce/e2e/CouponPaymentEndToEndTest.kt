package com.commerce.e2e

import com.commerce.e2e.steps.AccountSteps
import com.commerce.e2e.steps.CartSteps
import com.commerce.e2e.steps.CouponSteps
import com.commerce.e2e.steps.OrderSteps
import com.commerce.e2e.steps.PaymentPreparation
import com.commerce.e2e.steps.PaymentSteps
import com.commerce.e2e.steps.ProductSteps
import com.commerce.support.Http
import com.commerce.support.HttpResult
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class CouponPaymentEndToEndTest {
    private val gateway = Http { E2eEnv.gatewayUrl }
    private val accountSteps = AccountSteps(gateway)
    private val productSteps = ProductSteps()
    private val couponSteps = CouponSteps()
    private val cartSteps = CartSteps()
    private val orderSteps = OrderSteps()
    private val paymentSteps = PaymentSteps(gateway)
    private val admin by lazy { accountSteps.register(admin = true) }
    private val customer = accountSteps.register()

    @Test
    fun `카드가 거절되면 쿠폰이 풀리고 다른 카드로 다시 결제할 수 있다`() {
        val laptop = productSteps.create(admin = admin, price = 20_000)
        val couponId = couponSteps.issue(customer, couponSteps.createFixedAmountTemplate(admin, discount = 3_000))
        cartSteps.add(account = customer, product = laptop, quantity = 1)
        E2eEnv.fakePg.inject("DECLINE")
        val (orderId, firstAttempt) = orderSteps.place(customer, couponId, laptop)
        confirm(orderId, firstAttempt).status shouldBe 402
        eventually { couponSteps.status(customer, couponId) shouldBe "ISSUED" }

        val secondAttempt = prepareAgain(orderId, couponId)
        (secondAttempt.attemptId == firstAttempt.attemptId) shouldBe false
        confirm(orderId, secondAttempt).status shouldBe 200
        eventually { couponSteps.status(customer, couponId) shouldBe "USED" }
    }

    @Test
    fun `부분 취소 뒤 주문은 결제 완료로 남고 남은 수량까지 취소하면 쿠폰이 돌아온다`() {
        val pen = productSteps.create(admin = admin, price = 10_000)
        val couponId = couponSteps.issue(customer, couponSteps.createFixedAmountTemplate(admin, discount = 3_000))
        cartSteps.add(account = customer, product = pen, quantity = 2)
        val (orderId, preparation) = orderSteps.place(customer, couponId, pen)
        confirm(orderId, preparation).status shouldBe 200
        eventually { couponSteps.status(customer, couponId) shouldBe "USED" }
        val itemId = orderSteps.itemIds(customer, orderId).single()

        orderSteps.cancel(
            account = customer,
            orderId = orderId,
            quantities = mapOf(itemId to 1),
        ) shouldBe 8_500L
        orderSteps.status(customer, orderId) shouldBe "PAID"

        orderSteps.cancel(account = customer, orderId = orderId) shouldBe 8_500L
        eventually { couponSteps.status(customer, couponId) shouldBe "ISSUED" }
    }

    // 왜: 쿠폰이 풀려도 첫 시도는 해제 결과가 order에 닿아야 닫히므로 그 전의 준비는 409(진행 중인 시도)로 거절됨
    private fun prepareAgain(orderId: Long, couponId: Long): PaymentPreparation {
        var preparation: PaymentPreparation? = null
        eventually { preparation = paymentSteps.prepare(account = customer, orderId = orderId, couponId = couponId) }
        return checkNotNull(preparation)
    }

    private fun confirm(orderId: Long, preparation: PaymentPreparation): HttpResult {
        return paymentSteps.confirm(
            account = customer,
            orderId = orderId,
            preparation = preparation,
            paymentKey = paymentSteps.authenticateAtCheckout(preparation),
        )
    }
}
