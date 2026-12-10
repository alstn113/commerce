package com.commerce.e2e

import com.commerce.e2e.steps.Account
import com.commerce.e2e.steps.AccountSteps
import com.commerce.e2e.steps.CartSteps
import com.commerce.e2e.steps.CouponSteps
import com.commerce.e2e.steps.NotificationSteps
import com.commerce.e2e.steps.OrderSteps
import com.commerce.e2e.steps.PaymentSteps
import com.commerce.e2e.steps.ProductSteps
import com.commerce.support.Http
import com.commerce.support.eventually
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class PaymentUnknownEndToEndTest {
    private val gateway = Http { E2eEnv.gatewayUrl }
    private val accountSteps = AccountSteps(gateway)
    private val paymentSteps = PaymentSteps(gateway)
    private val productSteps = ProductSteps()
    private val couponSteps = CouponSteps()
    private val cartSteps = CartSteps()
    private val orderSteps = OrderSteps()
    private val notificationSteps = NotificationSteps()

    @Test
    fun `승인 응답을 잃어도 쿠폰은 예약된 채 기다리고 웹훅이 오면 결제와 쿠폰 확정이 끝난다`() {
        val admin = accountSteps.register(admin = true)
        val customer = accountSteps.register()
        val laptop = productSteps.create(admin = admin, price = 20_000)
        val couponId = couponSteps.issue(customer, couponSteps.createFixedAmountTemplate(admin, discount = 3_000))
        cartSteps.add(account = customer, product = laptop, quantity = 1)
        val (orderId, preparation) = orderSteps.place(customer, couponId, laptop)

        E2eEnv.fakePg.inject("TIMEOUT_AFTER_APPROVE")
        paymentSteps
            .confirm(
                account = customer,
                orderId = orderId,
                preparation = preparation,
                paymentKey = paymentSteps.authenticateAtCheckout(preparation),
            ).status shouldBe 202
        orderSteps.status(customer, orderId) shouldBe "PAYING"
        couponSteps.status(customer, couponId) shouldBe "RESERVED"

        repeat(2) {
            paymentSteps.receiveWebhook(preparation).status shouldBe 200
        }

        eventually {
            orderSteps.status(customer, orderId) shouldBe "PAID"
            couponSteps.status(customer, couponId) shouldBe "USED"
            notificationSteps.list(customer).map { notification -> notification["type"] } shouldContainExactly
                listOf("ORDER_PAID")
        }
    }

    @Test
    fun `주문 프로세스를 재시작해도 웹훅 없이 이미 승인한 결제를 복구합니다`() {
        val admin = accountSteps.register(admin = true)
        val customer = accountSteps.register()
        val laptop = productSteps.create(admin = admin, price = 20_000)
        val couponId = couponSteps.issue(customer, couponSteps.createFixedAmountTemplate(admin, discount = 3_000))
        cartSteps.add(account = customer, product = laptop, quantity = 1)
        val (orderId, preparation) = orderSteps.place(customer, couponId, laptop)

        E2eEnv.fakePg.inject("TIMEOUT_AFTER_APPROVE")
        paymentSteps
            .confirm(
                account = customer,
                orderId = orderId,
                preparation = preparation,
                paymentKey = paymentSteps.authenticateAtCheckout(preparation),
            ).status shouldBe 202

        val secondOrder = Http { E2eEnv.orderUrls[1] }.withToken(customer.accessToken)
        val observer = Account(customer.userId, secondOrder, customer.accessToken)
        E2eEnv.order.stop()
        try {
            orderSteps.status(observer, orderId) shouldBe "PAYING"
            couponSteps.status(customer, couponId) shouldBe "RESERVED"
        } finally {
            E2eEnv.order.start().awaitStarted()
        }

        eventually(20_000) {
            orderSteps.status(customer, orderId) shouldBe "PAID"
            couponSteps.status(customer, couponId) shouldBe "USED"
            notificationSteps.list(customer).map { it["type"] } shouldContainExactly listOf("ORDER_PAID")
        }
    }
}
