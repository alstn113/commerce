package com.commerce.e2e

import com.commerce.e2e.steps.AccountSteps
import com.commerce.e2e.steps.CartSteps
import com.commerce.e2e.steps.CouponSteps
import com.commerce.e2e.steps.OrderSteps
import com.commerce.e2e.steps.PaymentPreparation
import com.commerce.e2e.steps.PaymentSteps
import com.commerce.e2e.steps.ProductSteps
import com.commerce.support.Http
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class CheckoutEndToEndTest {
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
    fun `주문서에서 쿠폰을 골라 결제하기를 두 번 눌러도 주문은 하나이고 결제와 쿠폰 사용까지 끝난다`() {
        val laptop = productSteps.create(admin = admin, price = 20_000)
        val couponId = couponSteps.issue(customer, couponSteps.createFixedAmountTemplate(admin, discount = 3_000))
        cartSteps.add(account = customer, product = laptop, quantity = 1)

        val sheet = orderSteps.checkout(customer, laptop)
        val checkoutId = (sheet.map["checkoutId"] as Number).toLong()
        sheet.map["couponsAvailable"] shouldBe true
        (sheet.map["payAmount"] as Number).toLong() shouldBe 20_000L
        val offered = (sheet.map["coupons"] as List<*>).single() as Map<*, *>
        (offered["userCouponId"] as Number).toLong() shouldBe couponId
        offered["discountAmount"] shouldBe 3_000
        offered["payAmount"] shouldBe 17_000
        couponSteps.status(customer, couponId) shouldBe "ISSUED"

        val stale = orderSteps.pay(customer, checkoutId = checkoutId, expectedAmount = 17_000)
        stale.status shouldBe 409
        stale.map["code"] shouldBe "CHECKOUT_AMOUNT_MISMATCH"
        val selected = orderSteps.selectCoupon(customer, checkoutId = checkoutId, couponId = couponId)
        (selected.map["payAmount"] as Number).toLong() shouldBe 17_000L
        couponSteps.status(customer, couponId) shouldBe "ISSUED"

        val first = orderSteps.pay(customer, checkoutId = checkoutId, expectedAmount = 17_000)
        val second = orderSteps.pay(customer, checkoutId = checkoutId, expectedAmount = 17_000)

        first.status shouldBe 200
        second.body shouldBe first.body
        val orderId = (first.map["orderId"] as Number).toLong()
        couponSteps.status(customer, couponId) shouldBe "RESERVED"
        val preparation = PaymentPreparation(
            attemptId = first.map["attemptId"] as String,
            amount = (first.map["amount"] as Number).toLong(),
        )
        preparation.amount shouldBe 17_000L
        paymentSteps
            .confirm(
                account = customer,
                orderId = orderId,
                preparation = preparation,
                paymentKey = paymentSteps.authenticateAtCheckout(preparation),
            ).status shouldBe 200

        eventually {
            orderSteps.status(customer, orderId) shouldBe "PAID"
            couponSteps.status(customer, couponId) shouldBe "USED"
        }
        val ordered = customer.api.get("/api/v1/checkouts/$checkoutId")
        ordered.map["status"] shouldBe "ORDERED"
        (ordered.map["orderId"] as Number).toLong() shouldBe orderId
    }
}
