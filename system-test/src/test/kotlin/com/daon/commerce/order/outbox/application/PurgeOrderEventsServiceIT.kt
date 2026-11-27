package com.daon.commerce.order.outbox.application

import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.TestClock
import com.daon.commerce.system.support.toTimestamp
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Instant
import java.util.UUID

class PurgeOrderEventsServiceIT : AbstractIntegrationTest() {
    @Autowired lateinit var purgeOrderEventsService: PurgeOrderEventsService

    private fun insertEvent(
        status: String,
        createdAt: Instant,
    ) {
        orderDatabase
            .sql(
                """
                INSERT INTO order_events(
                    event_id, order_id, user_id, type, payload, status, next_attempt_at, created_at
                )
                VALUES (?, 1, 1, 'ORDER_PAID', '{}', ?, ?, ?)
                """,
            ).params(UUID.randomUUID().toString(), status, createdAt.toTimestamp(), createdAt.toTimestamp())
            .update()
    }

    private fun remainingEvents(): List<String> {
        return orderDatabase
            .sql("SELECT status FROM order_events ORDER BY id")
            .query { resultSet, _ -> resultSet.getString(1) }
            .list()
    }

    @Test
    fun `보관 기간이 지난 발행 끝난 사건만 지우고 미발행 사건과 기간 안의 사건은 남긴다`() {
        val retentionStart = TestClock.instant().minus(PurgeOrderEventsService.RETENTION)
        insertEvent("PUBLISHED", retentionStart.minusSeconds(1))
        insertEvent("PUBLISHED", retentionStart)
        insertEvent("PUBLISHED", TestClock.instant())
        insertEvent("PENDING", retentionStart.minusSeconds(1))
        insertEvent("SENDING", retentionStart.minusSeconds(1))

        purgeOrderEventsService() shouldBe 1

        remainingEvents() shouldContainExactly listOf("PUBLISHED", "PUBLISHED", "PENDING", "SENDING")
    }

    @Test
    fun `한 번에 배치 크기만큼만 지우고 남은 만큼은 다음 호출이 지운다`() {
        val expired = TestClock.instant().minus(PurgeOrderEventsService.RETENTION).minusSeconds(1)
        repeat(PurgeOrderEventsService.BATCH_SIZE + 1) { insertEvent("PUBLISHED", expired) }

        purgeOrderEventsService() shouldBe PurgeOrderEventsService.BATCH_SIZE
        remainingEvents().size shouldBe 1
        purgeOrderEventsService() shouldBe 1
        remainingEvents() shouldBe emptyList()
    }
}
