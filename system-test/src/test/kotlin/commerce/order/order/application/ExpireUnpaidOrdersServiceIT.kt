package commerce.order.order.application

import commerce.order.payment.application.dto.ConfirmPaymentCommand
import commerce.order.payment.application.dto.PreparePaymentCommand
import commerce.system.support.AbstractIntegrationTest
import commerce.system.support.TestClock
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import java.time.Duration

class ExpireUnpaidOrdersServiceIT : AbstractIntegrationTest() {
    @Test
    fun `결제창을 떠난 주문은 만료하며 쿠폰을 풀고 재고를 되돌린다`() {
        val productId = product(20_000, stock = 1)
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, productId to 1)
        val prepared = preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = userCouponId,
            ),
        )
        TestClock.advance(Duration.ofMinutes(16))

        expireUnpaidOrdersService() shouldBe 1
        orderStatus(orderId) shouldBe "EXPIRED"
        stock(productId) shouldBe 1
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"

        confirmPaymentService(
            ConfirmPaymentCommand(
                orderId = orderId,
                userId = 1,
                attemptId = prepared.attemptId!!,
                paymentKey = widget(prepared),
                amount = prepared.amount!!,
            ),
        ).code shouldBe "ATTEMPT_NOT_READY"
        fakeTossPayments.confirmCalls.get() shouldBe 0
    }

    @Test
    fun `예약 직후 만료 배치가 끼어들어도 해제는 한 번만 보낸다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        faultyCouponHttp.afterReserve = {
            TestClock.advance(Duration.ofMinutes(16))
            expireUnpaidOrdersService()
        }
        preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = userCouponId,
            ),
        ).code shouldBe "ORDER_EXPIRED"
        outboxRows().map { row -> row.first } shouldBe listOf("release")
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
        attempts(orderId).single().status shouldBe "CLOSED"
    }

    @Test
    fun `미결제 만료도 사건을 남겨 알림이 가게 한다`() {
        val orderId = orderOf(1, product(20_000) to 1)
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrdersService()
        relayOrderEventsService()
        eventually {
            inbox(orderId) shouldContainExactly listOf("ORDER_EXPIRED")
        }
        dispatchNotificationsService()
        fakeMessageSender.sent.single().message shouldContain "결제 기한"
    }
}
