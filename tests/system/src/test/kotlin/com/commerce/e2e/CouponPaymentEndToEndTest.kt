package com.commerce.e2e

import com.commerce.e2e.steps.Account
import com.commerce.e2e.steps.AccountSteps
import com.commerce.e2e.steps.CartSteps
import com.commerce.e2e.steps.CouponSteps
import com.commerce.e2e.steps.NotificationSteps
import com.commerce.e2e.steps.OrderSteps
import com.commerce.e2e.steps.PaymentPreparation
import com.commerce.e2e.steps.PaymentSteps
import com.commerce.e2e.steps.ProductSteps
import com.commerce.support.Http
import com.commerce.support.HttpResult
import com.commerce.support.consistently
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test

class CouponPaymentEndToEndTest {
    private val gateway = Http { E2eEnv.gatewayUrl }
    private val accountSteps = AccountSteps(gateway)
    private val productSteps = ProductSteps()
    private val couponSteps = CouponSteps()
    private val cartSteps = CartSteps()
    private val orderSteps = OrderSteps()
    private val paymentSteps = PaymentSteps(gateway)
    private val notificationSteps = NotificationSteps()
    private val admin by lazy { accountSteps.register(admin = true) }
    private val customer = accountSteps.register()

    @Test
    fun `쿠폰으로 결제하면 쿠폰이 사용되고 결제 완료 알림이 간다`() {
        val laptop = productSteps.create(admin = admin, price = 20_000)
        val couponId = couponSteps.issue(customer, couponSteps.createFixedAmountTemplate(admin, discount = 3_000))

        cartSteps.add(account = customer, product = laptop, quantity = 1)
        val orderId = orderSteps.place(customer, laptop)
        val preparation = paymentSteps.prepare(account = customer, orderId = orderId, couponId = couponId)
        preparation.amount shouldBe 17_000L
        couponSteps.status(customer, couponId) shouldBe "RESERVED"

        confirm(orderId, preparation).status shouldBe 200

        eventually {
            orderSteps.status(customer, orderId) shouldBe "PAID"
            couponSteps.status(customer, couponId) shouldBe "USED"
            val messages = notificationSteps.list(customer).map { notification -> notification["message"] as String }
            messages.size shouldBe 1
            messages.single() shouldContain "17000원"
        }
    }

    @Test
    fun `카드가 거절되면 쿠폰이 풀리고 다른 카드로 다시 결제할 수 있다`() {
        val laptop = productSteps.create(admin = admin, price = 20_000)
        val couponId = couponSteps.issue(customer, couponSteps.createFixedAmountTemplate(admin, discount = 3_000))
        cartSteps.add(account = customer, product = laptop, quantity = 1)
        val orderId = orderSteps.place(customer, laptop)

        E2eEnv.fakePg.inject("DECLINE")
        val firstAttempt = paymentSteps.prepare(account = customer, orderId = orderId, couponId = couponId)
        confirm(orderId, firstAttempt).status shouldBe 402
        eventually { couponSteps.status(customer, couponId) shouldBe "ISSUED" }

        val secondAttempt = prepareAgain(orderId, couponId)
        (secondAttempt.attemptId == firstAttempt.attemptId) shouldBe false
        confirm(orderId, secondAttempt).status shouldBe 200
        eventually { couponSteps.status(customer, couponId) shouldBe "USED" }
    }

    @Test
    fun `결제한 주문을 전체 취소하면 환불되고 쿠폰이 돌아온다`() {
        val laptop = productSteps.create(admin = admin, price = 20_000, stock = 5)
        val couponId = couponSteps.issue(customer, couponSteps.createFixedAmountTemplate(admin, discount = 3_000))
        cartSteps.add(account = customer, product = laptop, quantity = 1)
        val orderId = orderSteps.place(customer, laptop)
        val preparation = paymentSteps.prepare(account = customer, orderId = orderId, couponId = couponId)
        confirm(orderId, preparation).status shouldBe 200
        eventually { couponSteps.status(customer, couponId) shouldBe "USED" }

        orderSteps.cancel(account = customer, orderId = orderId) shouldBe 17_000L

        eventually {
            orderSteps.status(customer, orderId) shouldBe "CANCELED"
            couponSteps.status(customer, couponId) shouldBe "ISSUED"
            productSteps.stock(laptop) shouldBe 5
        }
    }

    @Test
    fun `일부를 먼저 취소하면 쿠폰은 그대로이고 남은 수량까지 취소하면 그때 돌아온다`() {
        val pen = productSteps.create(admin = admin, price = 10_000)
        val couponId = couponSteps.issue(customer, couponSteps.createFixedAmountTemplate(admin, discount = 3_000))
        cartSteps.add(account = customer, product = pen, quantity = 2)
        val orderId = orderSteps.place(customer, pen)
        val preparation = paymentSteps.prepare(account = customer, orderId = orderId, couponId = couponId)
        confirm(orderId, preparation).status shouldBe 200
        eventually { couponSteps.status(customer, couponId) shouldBe "USED" }
        val itemId = orderSteps.itemIds(customer, orderId).single()

        orderSteps.cancel(
            account = customer,
            orderId = orderId,
            quantities = mapOf(itemId to 1),
        ) shouldBe 8_500L
        consistently(KEEP_CHECK_MILLIS) { couponSteps.status(customer, couponId) shouldBe "USED" }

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

    companion object {
        private const val KEEP_CHECK_MILLIS = 2_000L
    }
}
