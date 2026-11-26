package commerce.notification.application

import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.springframework.transaction.support.TransactionCallback
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class DispatchNotificationsServiceTest : DescribeSpec({
    class MovingClock(var now: Instant) : Clock() {
        override fun instant() = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?) = this
    }

    describe("묶음 임대") {
        it("남은 임대가 발송 한 번보다 짧으면 멈춰, 다른 인스턴스가 다시 집은 행을 또 보내지 않는다") {
            val clock = MovingClock(Instant.parse("2026-11-26T00:00:00Z"))
            val repo = mockk<NotificationRepository>(relaxed = true)
            every { repo.claim(any(), any(), any(), any()) } returns (1L..5L).map { PendingNotification(it, 1, "m", 0) }
            every { repo.markSent(any(), any(), any()) } returns true
            var sends = 0
            val slowVendor = object : MessageSenderPort {
                override fun send(userId: Long, message: String, idempotencyKey: String) { sends++; clock.now = clock.now.plus(Duration.ofSeconds(10)) }
            }
            val tx = mockk<TransactionTemplate>()
            every { tx.execute(any<TransactionCallback<Any>>()) } answers { firstArg<TransactionCallback<Any>>().doInTransaction(mockk()) }

            DispatchNotificationsService(repo, slowVendor, clock, tx, DispatchPolicy(5))()

            // 임대 30초, 발송 10초씩: 0·10·20초에 보내고, 30초에는 남은 임대(0초)가 제한 시간(5초)보다 짧아 멈춤
            sends shouldBe 3
        }
    }

    describe("늦은 알림") {
        it("사건 뒤 30분이 지나도록 못 보낸 알림은 보내지 않고 닫는다") {
            val now = Instant.parse("2026-11-26T01:00:00Z")
            val clock = MovingClock(now)
            val repo = mockk<NotificationRepository>(relaxed = true)
            every { repo.claim(any(), any(), any(), any()) } returns listOf(
                PendingNotification(1, 1, "늦음", 3, now.minus(Duration.ofMinutes(31))),
                PendingNotification(2, 1, "제때", 0, now.minus(Duration.ofMinutes(1))),
            )
            every { repo.markSent(any(), any(), any()) } returns true
            val sent = mutableListOf<String>()
            val vendor = object : MessageSenderPort { override fun send(userId: Long, message: String, idempotencyKey: String) { sent += message } }
            val tx = mockk<TransactionTemplate>()
            every { tx.execute(any<TransactionCallback<Any>>()) } answers { firstArg<TransactionCallback<Any>>().doInTransaction(mockk()) }

            DispatchNotificationsService(repo, vendor, clock, tx, DispatchPolicy(5))()

            sent shouldBe listOf("제때")
            io.mockk.verify { repo.markFailed(1, any(), commerce.notification.domain.NotificationStatus.DEAD, any(), "STALE") }
        }
    }

    describe("앞 알림이 늦어졌을 때") {
        it("같은 주문에 더 새 알림이 있으면 앞 알림은 보내지 않고 새 알림만 보낸다") {
            val now = Instant.parse("2026-11-26T01:00:00Z")
            val repo = mockk<NotificationRepository>(relaxed = true)
            every { repo.claim(any(), any(), any(), any()) } returns listOf(
                PendingNotification(1, 1, "결제 완료(재시도)", 2, now, orderId = 7),
                PendingNotification(2, 1, "취소", 0, now, orderId = 7),
            )
            every { repo.hasNewer(1, 7) } returns true
            every { repo.hasNewer(2, 7) } returns false
            every { repo.markSent(any(), any(), any()) } returns true
            val sent = mutableListOf<String>()
            val vendor = object : MessageSenderPort { override fun send(userId: Long, message: String, idempotencyKey: String) { sent += message } }
            val tx = mockk<TransactionTemplate>()
            every { tx.execute(any<TransactionCallback<Any>>()) } answers { firstArg<TransactionCallback<Any>>().doInTransaction(mockk()) }

            DispatchNotificationsService(repo, vendor, MovingClock(now), tx, DispatchPolicy(5))()

            sent shouldBe listOf("취소")
            io.mockk.verify { repo.markFailed(1, any(), commerce.notification.domain.NotificationStatus.DEAD, any(), "SUPERSEDED") }
        }
    }
})
