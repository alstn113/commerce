package commerce.order.outbox.infra

import commerce.order.outbox.application.port.CouponOutboxRepository
import commerce.order.outbox.domain.CouponCommand
import commerce.system.support.AbstractIntegrationTest
import commerce.system.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration

class CouponOutboxPersistenceAdapterIT : AbstractIntegrationTest() {
    @Autowired lateinit var couponOutboxRepository: CouponOutboxRepository

    @Test
    fun `임대가 만료된 행을 새 행보다 먼저 돌려주어 죽은 작업자의 명령부터 보낸다`() {
        val now = TestClock.instant()
        listOf("usage-due", "usage-expired").forEach { usageId ->
            couponOutboxRepository.enqueue(
                orderId = 1,
                usageId = usageId,
                command = CouponCommand.Confirm(1000),
                now = now,
            )
        }
        orderDatabase
            .sql("UPDATE outbox SET status = 'SENDING', lease_token = 'dead', lease_until = ? WHERE usage_id = ?")
            .param(now.minus(Duration.ofSeconds(1)))
            .param("usage-expired")
            .update()

        val claimed = couponOutboxRepository.claim(
            limit = 20,
            now = now,
            leaseUntil = now.plus(Duration.ofSeconds(30)),
            token = "live",
        )

        claimed.map { command -> command.usageId } shouldBe listOf("usage-expired", "usage-due")
    }
}
