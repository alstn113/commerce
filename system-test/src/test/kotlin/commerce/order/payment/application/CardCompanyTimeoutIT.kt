package commerce.order.payment.application

import commerce.order.cancel.application.dto.*
import commerce.order.cancel.application.exception.*
import commerce.order.cancel.application.port.*
import commerce.order.cart.application.dto.*
import commerce.order.cart.application.port.*
import commerce.order.common.application.exception.*
import commerce.order.common.application.port.*
import commerce.order.order.application.dto.*
import commerce.order.order.application.exception.*
import commerce.order.order.application.port.*
import commerce.order.outbox.application.dto.*
import commerce.order.outbox.application.port.*
import commerce.order.payment.application.dto.*
import commerce.order.payment.application.exception.*
import commerce.order.payment.application.port.*
import commerce.order.payment.infra.toss.FakeTossPayments.Fault
import commerce.order.product.application.port.*
import commerce.order.reconciliation.application.ReconcileTransactionsService
import commerce.order.reconciliation.application.dto.*
import commerce.order.reconciliation.application.port.*
import commerce.order.reconciliation.domain.ReconciliationIssue
import commerce.system.support.*
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import commerce.order.reconciliation.application.dto.ReconcileTransactionsCommand
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId

class CardCompanyTimeoutIT : AbstractIntegrationTest() {
    @Autowired lateinit var reconcileTransactionsService: ReconcileTransactionsService

    @Test
    fun `카드사 응답이 늦으면 결과 불명으로 쿠폰·재고를 쥐고 카드사가 승인하면 대조가 결제 완료로 맞춘다`() {
        val productId = product(
            price = 20_000,
            stock = 1,
        )
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, productId to 1)
        pg.inject(Fault.CARD_COMPANY_TIMEOUT)
        val paid = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        paid.code shouldBe "PAYMENT_UNKNOWN"
        couponStatus(userCouponId) shouldBe "RESERVED"
        stock(productId) shouldBe 0

        TestClock.advance(Duration.ofMinutes(2))
        reconcilePayments()
        orderStatus(orderId) shouldBe "PAYING"

        pg.resolveCardCompany(
            orderId = paid.attemptId!!,
            approved = true,
        )
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePayments()
        orderStatus(orderId) shouldBe "PAID"
        relayAll()
        couponStatus(userCouponId) shouldBe "USED"
    }

    @Test
    fun `카드사가 결국 실패하면 최종 실패로 보고 쿠폰을 푼다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.CARD_COMPANY_TIMEOUT)
        val paid = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        pg.resolveCardCompany(
            orderId = paid.attemptId!!,
            approved = false,
        )
        TestClock.advance(Duration.ofMinutes(2))
        reconcilePayments()
        orderStatus(orderId) shouldBe "PENDING"
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
    }

    @Test
    fun `카드사 결론이 30분 넘게 안 나면 사람에게 넘기고 나중에 승인이 나면 거래 대사가 반영한다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.CARD_COMPANY_TIMEOUT)
        val paid = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        TestClock.advance(Duration.ofMinutes(31))
        reconcilePayments()
        attempts(orderId).single().status shouldBe "MANUAL_REVIEW"
        couponStatus(userCouponId) shouldBe "RESERVED"

        pg.resolveCardCompany(
            orderId = paid.attemptId!!,
            approved = true,
        )
        val result = reconcileTransactionsService(
            ReconcileTransactionsCommand(
                from = TestClock.instant().minus(Duration.ofHours(2)),
                to = TestClock.instant().plusSeconds(1),
            ),
        )
        result.issues shouldBe mapOf(ReconciliationIssue.APPLY_APPROVAL to 1)
        orderStatus(orderId) shouldBe "PAID"
    }

    @Test
    fun `카드사가 거절하면 바로 실패로 보고 쿠폰을 푼다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        pg.inject(Fault.CARD_COMPANY_REJECT)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).code shouldBe "CARD_DECLINED"
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
    }
}
