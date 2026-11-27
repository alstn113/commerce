package commerce.order.order.application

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
import commerce.order.outbox.domain.CouponCommand
import commerce.order.outbox.domain.ReleaseReason
import commerce.order.payment.application.AttemptReleaseHandler
import commerce.order.payment.application.dto.*
import commerce.order.payment.application.exception.*
import commerce.order.payment.application.port.*
import commerce.order.payment.domain.AttemptStatus
import commerce.order.payment.domain.PaymentAttempt
import commerce.order.product.application.port.*
import commerce.order.reconciliation.application.dto.*
import commerce.order.reconciliation.application.port.*
import io.kotest.core.spec.style.DescribeSpec
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class OrderExpiryHandlerTest : DescribeSpec({
    describe("만료와 결제 준비가 겹칠 때") {
        it("읽은 뒤 시도가 RESERVING → READY로 바뀌어도 쿠폰 해제를 보낸다") {
            val now = Instant.parse("2026-11-26T00:00:00Z")
            val orders = mockk<OrderRepository>(relaxed = true) { every { expire(1, now) } returns true }
            val outbox = mockk<CouponOutboxRepository>(relaxed = true)
            val attempts = mockk<PaymentAttemptRepository>(relaxed = true)
            // 만료 배치는 잠그지 않고 읽으므로 RESERVING을 봅니다. 그사이 결제 준비가 READY로 커밋했습니다.
            every { attempts.attemptsOf(1, any()) } returns listOf(PaymentAttempt("a", 1, AttemptStatus.RESERVING, 9, "a_9", 0, null))
            val from = slot<Set<AttemptStatus>>()
            every { attempts.move("a", capture(from), AttemptStatus.RELEASING, now) } answers { AttemptStatus.READY in from.captured }

            val releaser = AttemptReleaseHandler(attempts, outbox, Clock.fixed(now, ZoneOffset.UTC))
            OrderExpiryHandler(orders, attempts, releaser, mockk(relaxed = true)).expire(1, now)

            verify { outbox.enqueue(1, "a_9", CouponCommand.Release(ReleaseReason.EXPIRED_UNPAID), now) }
        }
    }
})
