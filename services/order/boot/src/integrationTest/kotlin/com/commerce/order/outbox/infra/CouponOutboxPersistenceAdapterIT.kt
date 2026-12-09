package com.commerce.order.outbox.infra

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.outbox.application.CouponOutboxRepository
import com.commerce.order.outbox.domain.CouponCommand
import com.commerce.order.outbox.domain.CouponCommandReference
import com.commerce.order.outbox.domain.CouponCommandType
import com.commerce.order.toTimestamp
import com.commerce.support.TestClock
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.time.Duration
import java.time.Instant

class CouponOutboxPersistenceAdapterIT : OrderIntegrationTest() {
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
            .sql(
                "UPDATE coupon_usage_commands SET status = 'SENDING', lease_token = 'dead', lease_until = ? WHERE usage_id = ?",
            ).param(now.minus(Duration.ofSeconds(1)))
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

    @Test
    fun `결과로 닫는 갱신은 id 주문 사용 명령이 모두 맞고 보낸 행이나 대기 행일 때만 먹는다`() {
        val sendingId = row(status = "SENDING")
        val pendingId = row(status = "PENDING")

        listOf(
            finish(id = sendingId + 100),
            finish(id = sendingId, orderId = ORDER_ID + 1),
            finish(id = sendingId, usageId = "other"),
            finish(id = sendingId, type = CouponCommandType.RELEASE),
        ).forEach { finished -> finished shouldBe false }
        statusOf(sendingId) shouldBe "SENDING"

        finish(id = sendingId) shouldBe true
        finish(id = pendingId, done = false) shouldBe true
        statusOf(sendingId) shouldBe "DONE"
        statusOf(pendingId) shouldBe "FAILED"
        orderDatabase
            .sql("SELECT last_result FROM coupon_usage_commands WHERE id = ?")
            .param(sendingId)
            .query(String::class.java)
            .single() shouldBe "OK"
    }

    @Test
    fun `닫힌 행은 어떤 결과로도 다시 열리거나 바뀌지 않는다`() {
        val doneId = row(status = "DONE")
        val failedId = row(status = "FAILED")

        listOf(doneId, failedId).forEach { id ->
            finish(id = id) shouldBe false
            finish(id = id, done = false) shouldBe false
            postpone(id) shouldBe false
        }

        statusOf(doneId) shouldBe "DONE"
        statusOf(failedId) shouldBe "FAILED"
    }

    @Test
    fun `다시 보내라는 결과는 보낸 행만 시도를 올리지 않고 대기로 돌린다`() {
        val sendingId = row(status = "SENDING", attempts = 2)
        val pendingId = row(status = "PENDING", attempts = 2)

        postpone(sendingId, usageId = "other") shouldBe false
        postpone(pendingId) shouldBe false
        statusOf(sendingId) shouldBe "SENDING"

        postpone(sendingId) shouldBe true
        orderDatabase
            .sql("SELECT status, attempts, lease_token, last_result FROM coupon_usage_commands WHERE id = ?")
            .param(sendingId)
            .query { resultSet, _ ->
                listOf(
                    resultSet.getString(1),
                    resultSet.getInt(2),
                    resultSet.getString(3),
                    resultSet.getString(4),
                )
            }.single() shouldBe listOf("PENDING", 2, null, "RETRY")
    }

    @Test
    fun `릴레이의 갱신은 자기 토큰의 보낸 행에만 먹는다`() {
        val sendingId = row(status = "SENDING", token = "mine")
        val closedId = row(status = "DONE", token = "mine")
        val pendingId = row(status = "PENDING", token = "mine")
        val deadline = Instant.parse("2026-11-26T03:01:00Z")

        listOf(sendingId, closedId, pendingId).forEach { id ->
            couponOutboxRepository.awaitResult(id = id, token = "other", resultDeadline = deadline) shouldBe false
            couponOutboxRepository.retry(id = id, token = "other", nextAttemptAt = deadline, why = "x") shouldBe false
            couponOutboxRepository.fail(id = id, token = "other", result = "x") shouldBe false
        }
        listOf(closedId, pendingId).forEach { id ->
            couponOutboxRepository.awaitResult(id = id, token = "mine", resultDeadline = deadline) shouldBe false
            couponOutboxRepository.retry(id = id, token = "mine", nextAttemptAt = deadline, why = "x") shouldBe false
            couponOutboxRepository.fail(id = id, token = "mine", result = "x") shouldBe false
        }
        statusOf(sendingId) shouldBe "SENDING"
        statusOf(closedId) shouldBe "DONE"
        statusOf(pendingId) shouldBe "PENDING"

        couponOutboxRepository.awaitResult(id = sendingId, token = "mine", resultDeadline = deadline) shouldBe true
        orderDatabase
            .sql("SELECT status, attempts, lease_until FROM coupon_usage_commands WHERE id = ?")
            .param(sendingId)
            .query { resultSet, _ ->
                Triple(resultSet.getString(1), resultSet.getInt(2), resultSet.getTimestamp(3).toInstant())
            }.single() shouldBe Triple("SENDING", 1, deadline)

        couponOutboxRepository.retry(id = sendingId, token = "mine", nextAttemptAt = deadline, why = "x") shouldBe true
        statusOf(sendingId) shouldBe "PENDING"
    }

    private fun row(status: String, attempts: Int = 0, token: String? = null): Long {
        val now = TestClock.instant()
        couponOutboxRepository.enqueue(
            orderId = ORDER_ID,
            usageId = USAGE_ID,
            command = CouponCommand.Confirm(1000),
            now = now,
        )
        val id = orderDatabase.sql("SELECT MAX(id) FROM coupon_usage_commands").query(Long::class.java).single()
        orderDatabase
            .sql(
                "UPDATE coupon_usage_commands SET status = ?, attempts = ?, lease_token = ?, lease_until = ? WHERE id = ?",
            ).param(status)
            .param(attempts)
            .param(token)
            .param(now.plusSeconds(30).toTimestamp())
            .param(id)
            .update()
        return id
    }

    private fun finish(
        id: Long,
        orderId: Long = ORDER_ID,
        usageId: String = USAGE_ID,
        type: CouponCommandType = CouponCommandType.CONFIRM,
        done: Boolean = true,
    ): Boolean {
        return couponOutboxRepository.finish(
            reference = CouponCommandReference(
                commandId = id,
                orderId = orderId,
                usageId = usageId,
                type = type,
            ),
            done = done,
            result = "OK",
        )
    }

    private fun postpone(id: Long, usageId: String = USAGE_ID): Boolean {
        return couponOutboxRepository.postpone(
            reference = CouponCommandReference(
                commandId = id,
                orderId = ORDER_ID,
                usageId = usageId,
                type = CouponCommandType.CONFIRM,
            ),
            nextAttemptAt = TestClock.instant().plusSeconds(1),
            why = "RETRY",
        )
    }

    private fun statusOf(id: Long): String {
        return orderDatabase
            .sql("SELECT status FROM coupon_usage_commands WHERE id = ?")
            .param(id)
            .query(String::class.java)
            .single()
    }

    companion object {
        const val ORDER_ID = 7L
        const val USAGE_ID = "usage_1"
    }
}
