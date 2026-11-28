package com.daon.commerce.order.payment.application

import com.daon.commerce.order.cancel.application.dto.CancelOrderCommand
import com.daon.commerce.order.common.domain.CancelFault
import com.daon.commerce.order.ordering.application.dto.OrderQuery
import com.daon.commerce.order.outbox.domain.CouponCommandType
import com.daon.commerce.order.payment.application.dto.PreparePaymentCommand
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.TestClock
import com.daon.commerce.system.support.toTimestamp
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import java.time.Duration
import java.time.Instant

class RelayCouponCommandsServiceIT : AbstractIntegrationTest() {
    private data class OutboxState(
        val status: String,
        val attempts: Int,
        val nextAttemptAt: Instant,
        val leaseUntil: Instant?,
        val lastResult: String?,
    )

    @Test
    fun `확정보다 복원이 먼저 도착하면 미뤘다가 순서를 회복한다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        faultyCouponCommandPublisher.fail(CouponCommandType.CONFIRM)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).code shouldBe "PAID"
        relayAll()
        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                quantities = null,
                fault = CancelFault.CUSTOMER,
            ),
        )
        relayAll()
        outboxRows() shouldBe listOf(
            Triple("confirm", "PENDING", 1),
            Triple("restore", "PENDING", 1),
        )
        outboxState("restore").lastResult shouldBe "RETRY CONFIRM_PENDING"
        couponStatus(userCouponId) shouldBe "RESERVED"

        TestClock.advance(Duration.ofMinutes(1))
        relayAll()
        outboxRows().map { row -> row.second } shouldBe listOf("DONE", "DONE")
        couponStatus(userCouponId) shouldBe "ISSUED"
        getOrderService(OrderQuery(orderId = orderId)).couponResult shouldBe "RESTORED"
    }

    @Test
    fun `발행이 예상 밖 예외로 실패한 행만 미루고 다음 행은 보낸다`() {
        val firstCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val secondCouponId = issued(
            templateId = template(),
            userId = 2,
        )
        val firstOrderId = orderOf(1, product(20_000) to 1)
        val secondOrderId = orderOf(2, product(20_000) to 1)
        pay(
            orderId = firstOrderId,
            userId = 1,
            userCouponId = firstCouponId,
        )
        pay(
            orderId = secondOrderId,
            userId = 2,
            userCouponId = secondCouponId,
        )
        faultyCouponCommandPublisher.fail(CouponCommandType.CONFIRM)
        relayAll()
        couponStatus(firstCouponId) shouldBe "RESERVED"
        couponStatus(secondCouponId) shouldBe "USED"
        TestClock.advance(Duration.ofMinutes(1))
        relayAll()
        couponStatus(firstCouponId) shouldBe "USED"
    }

    @Test
    fun `발행에 실패한 행은 시도를 올리고 백오프 뒤 다음 회차에 다시 발행한다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        faultyCouponCommandPublisher.fail(CouponCommandType.CONFIRM)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )

        relayCouponCommandsService() shouldBe 1

        val failed = outboxState("confirm")
        failed.status shouldBe "PENDING"
        failed.attempts shouldBe 1
        failed.nextAttemptAt shouldBe TestClock.instant().plusSeconds(1)
        failed.lastResult shouldBe "publish IllegalStateException"
        couponStatus(userCouponId) shouldBe "RESERVED"
        relayCouponCommandsService() shouldBe 0

        TestClock.advance(Duration.ofSeconds(1))
        whileResultsStopped { relayCouponCommandsService() shouldBe 1 }
        outboxState("confirm").attempts shouldBe 2
        relayAll()
        outboxState("confirm").status shouldBe "DONE"
        couponStatus(userCouponId) shouldBe "USED"
    }

    @Test
    fun `발행에 성공하면 결과 기한까지 보낸 행으로 두고 결과가 없으면 같은 명령을 다시 발행한다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        whileCouponStopped {
            val publishedAt = TestClock.instant()
            relayCouponCommandsService() shouldBe 1
            outboxState("confirm").status shouldBe "SENDING"
            outboxState("confirm").attempts shouldBe 1
            outboxState("confirm").leaseUntil shouldBe publishedAt.plusSeconds(30)

            TestClock.advance(Duration.ofSeconds(29))
            relayCouponCommandsService() shouldBe 0

            TestClock.advance(Duration.ofSeconds(2))
            relayCouponCommandsService() shouldBe 1
            outboxState("confirm").attempts shouldBe 2
        }
        relayAll()
        outboxState("confirm").status shouldBe "DONE"
        couponStatus(userCouponId) shouldBe "USED"
    }

    @Test
    fun `해제가 거절되면 시도를 사람이 볼 상태로 옮긴다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        val paid = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        relayAll()
        val usageId = "${paid.attemptId}_$userCouponId"
        orderDatabase
            .sql("UPDATE payment_attempts SET status = 'RELEASING' WHERE id = ?")
            .param(paid.attemptId)
            .update()
        orderDatabase
            .sql(
                """
                INSERT INTO coupon_commands(order_id, command, usage_id, payload, status, next_attempt_at, created_at)
                VALUES (?, 'release', ?, '{"reason":"PAYMENT_FAILED","seq":3}', 'PENDING', ?, ?)
                """,
            ).params(orderId, usageId, TestClock.instant().toTimestamp(), TestClock.instant().toTimestamp())
            .update()
        relayAll()
        attempts(orderId).single().status shouldBe "MANUAL_REVIEW"
        couponStatus(userCouponId) shouldBe "USED"
    }

    @Test
    fun `보내다 죽은 작업자의 행은 임대 기한이 지나면 다시 보낸다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        orderDatabase
            .sql(
                """
                UPDATE coupon_commands SET status = 'SENDING', lease_token = 'dead', lease_until = ?
                WHERE command = 'confirm'
                """,
            ).param(TestClock.instant().plusSeconds(30).toTimestamp())
            .update()
        relayCouponCommandsService() shouldBe 0
        couponStatus(userCouponId) shouldBe "RESERVED"
        TestClock.advance(Duration.ofSeconds(31))
        relayAll()
        couponStatus(userCouponId) shouldBe "USED"
        outboxRows().single().second shouldBe "DONE"
    }

    @Test
    fun `임대를 빼앗긴 늦은 작업자의 기록은 버려 닫힌 행을 다시 열지 않는다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        faultyCouponCommandPublisher.beforeOnce = CouponCommandType.CONFIRM to {
            TestClock.advance(Duration.ofSeconds(31))
            relayCouponCommandsService() shouldBe 1
            faultyCouponCommandPublisher.fail(CouponCommandType.CONFIRM)
        }
        relayCouponCommandsService()
        relayAll()
        val outboxRow = outboxRows().single()
        outboxRow.second shouldBe "DONE"
        outboxRow.third shouldBe 1
        couponStatus(userCouponId) shouldBe "USED"
    }

    @Test
    fun `확정이 같은 순번 다른 본문으로 거절되면 이행을 보류한다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        val paid = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        relayAll()
        orderDatabase
            .sql(
                """
                INSERT INTO coupon_commands(order_id, command, usage_id, payload, status, next_attempt_at, created_at)
                VALUES (?, 'confirm', ?, '{"discountAmount":1,"seq":2}', 'PENDING', ?, ?)
                """,
            ).params(
                orderId,
                "${paid.attemptId}_$userCouponId",
                TestClock.instant().toTimestamp(),
                TestClock.instant().toTimestamp(),
            )
            .update()
        relayAll()
        orderStatus(orderId) shouldBe "HOLD"
    }

    @Test
    fun `읽을 수 없는 행 하나는 실패로 닫고 다른 행은 계속 보낸다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        val earlier = TestClock.instant().minusSeconds(1).toTimestamp()
        orderDatabase
            .sql(
                """
                INSERT INTO coupon_commands(order_id, command, usage_id, payload, status, next_attempt_at, created_at)
                VALUES (?, 'release', 'x_1', '{"reason":"NEW_REASON_FROM_NEWER_VERSION","seq":3}', 'PENDING', ?, ?)
                """,
            ).params(orderId, earlier, earlier)
            .update()
        relayAll()
        couponStatus(userCouponId) shouldBe "USED"
        orderDatabase
            .sql("SELECT status FROM coupon_commands WHERE usage_id = 'x_1'")
            .query(String::class.java)
            .single() shouldBe "FAILED"
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `발행이 계속 실패하면 닫지 않고 다시 보내되 10번째부터 경보를 남긴다`(output: CapturedOutput) {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        preparePaymentService(
            PreparePaymentCommand(
                orderId = orderId,
                userId = 1,
                userCouponId = userCouponId,
            ),
        ).code shouldBe "READY"
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrdersService()
        repeat(10) {
            faultyCouponCommandPublisher.fail(CouponCommandType.RELEASE)
            relayCouponCommandsService()
            TestClock.advance(Duration.ofSeconds(61))
        }
        outboxRows().single().second shouldBe "PENDING"
        output.all shouldContain "unresolved after 10 attempts"
        output.all.contains("unresolved after 9 attempts") shouldBe false
        relayAll()
        couponStatus(userCouponId) shouldBe "ISSUED"
    }

    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `결과 없이 10번째 발행부터 경보를 남기고 결과 기한은 최대 60초까지 늘어난다`(output: CapturedOutput) {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        )
        whileCouponStopped {
            repeat(10) { round ->
                val publishedAt = TestClock.instant()
                relayCouponCommandsService() shouldBe 1
                outboxState("confirm").attempts shouldBe round + 1
                if (round == 9) {
                    outboxState("confirm").leaseUntil shouldBe publishedAt.plusSeconds(60)
                }
                TestClock.advance(Duration.ofSeconds(61))
            }
            output.all shouldContain "unresolved after 10 attempts"
            output.all.contains("unresolved after 9 attempts") shouldBe false
        }
        relayAll()
        outboxState("confirm").status shouldBe "DONE"
        couponStatus(userCouponId) shouldBe "USED"
    }

    private fun outboxState(command: String): OutboxState {
        return orderDatabase
            .sql(
                "SELECT status, attempts, next_attempt_at, lease_until, last_result FROM coupon_commands WHERE command = ?",
            )
            .param(command)
            .query { resultSet, _ ->
                OutboxState(
                    status = resultSet.getString(1),
                    attempts = resultSet.getInt(2),
                    nextAttemptAt = resultSet.getTimestamp(3).toInstant(),
                    leaseUntil = resultSet.getTimestamp(4)?.toInstant(),
                    lastResult = resultSet.getString(5),
                )
            }.single()
    }
}
