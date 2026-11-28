package com.daon.commerce.order.outbox.application

import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.TestClock
import com.daon.commerce.system.support.toTimestamp
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Instant

class PurgeCouponCommandsServiceIT : AbstractIntegrationTest() {
    @Autowired lateinit var purgeCouponCommandsService: PurgeCouponCommandsService

    private fun insertCommand(status: String, createdAt: Instant) {
        orderDatabase
            .sql(
                """
                INSERT INTO coupon_commands(order_id, command, usage_id, payload, status, next_attempt_at, created_at)
                VALUES (1, 'confirm', 'usage-1', '{}', ?, ?, ?)
                """,
            ).params(status, createdAt.toTimestamp(), createdAt.toTimestamp())
            .update()
    }

    private fun remainingCommands(): List<String> {
        return orderDatabase
            .sql("SELECT status FROM coupon_commands ORDER BY id")
            .query { resultSet, _ -> resultSet.getString(1) }
            .list()
    }

    @Test
    fun `보관 기간이 지난 종료 명령만 지우고 진행 중인 명령과 기간 안의 명령은 남긴다`() {
        val retentionStart = TestClock.instant().minus(PurgeCouponCommandsService.RETENTION)
        insertCommand("DONE", retentionStart.minusSeconds(1))
        insertCommand("FAILED", retentionStart.minusSeconds(1))
        insertCommand("DONE", retentionStart)
        insertCommand("PENDING", retentionStart.minusSeconds(1))
        insertCommand("SENDING", retentionStart.minusSeconds(1))

        purgeCouponCommandsService() shouldBe 2

        remainingCommands() shouldContainExactly listOf("DONE", "PENDING", "SENDING")
    }

    @Test
    fun `한 번에 배치 크기만큼만 지우고 남은 만큼은 다음 호출이 지운다`() {
        val expired = TestClock.instant().minus(PurgeCouponCommandsService.RETENTION).minusSeconds(1)
        repeat(PurgeCouponCommandsService.BATCH_SIZE + 1) { insertCommand("DONE", expired) }

        purgeCouponCommandsService() shouldBe PurgeCouponCommandsService.BATCH_SIZE
        remainingCommands().size shouldBe 1
        purgeCouponCommandsService() shouldBe 1
        remainingCommands() shouldBe emptyList()
    }
}
