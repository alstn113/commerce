package commerce.order.application

import commerce.order.domain.AttemptStatus
import commerce.order.domain.CouponCommand
import commerce.order.domain.ReleaseReason
import io.kotest.core.spec.style.DescribeSpec
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.verify
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import commerce.order.application.port.*
import commerce.order.application.dto.*
import commerce.order.application.exception.*

class OrderExpiryHandlerTest : DescribeSpec({
    describe("만료와 결제 준비가 겹칠 때") {
        it("읽은 뒤 시도가 RESERVING → READY로 바뀌어도 쿠폰 해제를 보낸다") {
            val now = Instant.parse("2026-11-26T00:00:00Z")
            val orders = mockk<OrderRepository>(relaxed = true) { every { expire(1, now) } returns true }
            val outbox = mockk<CouponOutboxRepository>(relaxed = true)
            val attempts = mockk<PaymentAttemptRepository>(relaxed = true)
            // 만료 배치는 잠그지 않고 읽으므로 RESERVING을 봅니다. 그사이 결제 준비가 READY로 커밋했습니다.
            every { attempts.attemptsOf(1, any()) } returns listOf(Attempt("a", 1, AttemptStatus.RESERVING, 9, "a_9", 0, null))
            val from = slot<Set<AttemptStatus>>()
            every { attempts.move("a", capture(from), AttemptStatus.RELEASING, now) } answers { AttemptStatus.READY in from.captured }

            val releaser = AttemptReleaseHandler(attempts, outbox, Clock.fixed(now, ZoneOffset.UTC))
            OrderExpiryHandler(orders, attempts, releaser, mockk(relaxed = true)).expire(1, now)

            verify { outbox.enqueue(1, "a_9", CouponCommand.Release(ReleaseReason.EXPIRED_UNPAID), now) }
        }
    }
})
