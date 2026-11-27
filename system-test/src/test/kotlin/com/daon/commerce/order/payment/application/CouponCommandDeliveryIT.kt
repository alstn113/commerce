package com.daon.commerce.order.payment.application

import com.daon.commerce.order.cancel.application.dto.CancelOrderCommand
import com.daon.commerce.order.common.domain.CancelFault
import com.daon.commerce.order.ordering.application.dto.OrderQuery
import com.daon.commerce.order.outbox.domain.CouponCommandType
import com.daon.commerce.order.payment.application.dto.PreparePaymentCommand
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.Env
import com.daon.commerce.system.support.MessageSignature
import com.daon.commerce.system.support.TestClock
import com.daon.commerce.system.support.TopicReader
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.longs.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import org.apache.kafka.clients.admin.AdminClient
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.TopicPartition
import org.junit.jupiter.api.Test
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Duration

class CouponCommandDeliveryIT : AbstractIntegrationTest() {
    private val objectMapper = jacksonObjectMapper()

    private data class Row(
        val command: String,
        val status: String,
        val attempts: Int,
        val lastResult: String?,
    )

    @Test
    fun `확정 발행이 막혀 복원이 먼저 도착해도 확정 뒤 같은 복원이 반영되어 보상과 복원 사건은 한 번이다`() {
        val userCouponId = issued(
            templateId = template(validDays = 1),
            userId = 1,
        )
        val orderId = orderOf(1, product(20_000) to 1)
        faultyCouponCommandPublisher.fail(CouponCommandType.CONFIRM)
        val usageId = usageIdOf(
            attemptId = pay(
                orderId = orderId,
                userId = 1,
                userCouponId = userCouponId,
            ).attemptId!!,
            userCouponId = userCouponId,
        )
        relayAll()
        TestClock.advance(Duration.ofDays(2))
        faultyCouponCommandPublisher.fail(CouponCommandType.CONFIRM)
        cancelAll(orderId = orderId, fault = CancelFault.SELLER)

        relayAll()

        outboxRowsOf(orderId).map { row -> row.command to row.status } shouldBe
            listOf("confirm" to "PENDING", "restore" to "PENDING")
        restoreRow(orderId).lastResult shouldBe "RETRY CONFIRM_PENDING"
        couponStatus(userCouponId) shouldBe "RESERVED"
        compensatedEvents(orderId) shouldBe 0

        TestClock.advance(Duration.ofMinutes(1))
        relayAll()

        outboxRowsOf(orderId).map { row -> row.status } shouldBe listOf("DONE", "DONE")
        couponStatus(userCouponId) shouldBe "USED"
        getOrderService(OrderQuery(orderId = orderId)).couponResult shouldBe "COMPENSATED"
        compensatedEvents(orderId) shouldBe 1
        compensationCoupons(usageId) shouldBe 1
    }

    @Test
    fun `소비 직후 재전송처럼 같은 명령을 한 번 더 받아도 쿠폰 상태 변경과 주문 후속 처리는 한 번이고 닫힌 행은 그대로다`() {
        val userCouponId = issued(
            templateId = template(validDays = 1),
            userId = 1,
        )
        val (orderId, usageId) = paidOrder(userCouponId, product(20_000) to 1)
        TestClock.advance(Duration.ofDays(2))
        TopicReader(COMMANDS_TOPIC).use { commands ->
            TopicReader(RESULTS_TOPIC).use { results ->
                cancelAll(orderId = orderId, fault = CancelFault.SELLER)
                relayAll()
                val published = commands.recordsOf(orderId.toString(), count = 1).single()
                val commandId = restoreCommandId(orderId)
                commandIdsOf(results.valuesOf(orderId.toString(), count = 1)) shouldBe listOf(commandId)
                val closed = restoreRow(orderId)
                closed.status shouldBe "DONE"
                compensatedEvents(orderId) shouldBe 1

                val duplicate = ProducerRecord(COMMANDS_TOPIC, published.key(), published.value())
                duplicate.headers().add(
                    MessageSignature.HEADER,
                    checkNotNull(published.headers().lastHeader(MessageSignature.HEADER)).value(),
                )
                rawProducer().use { producer -> producer.send(duplicate).get() }
                commandIdsOf(results.valuesOf(orderId.toString(), count = 2)) shouldBe listOf(commandId, commandId)
                awaitResultsProcessed(orderId)

                restoreRow(orderId) shouldBe closed
            }
        }
        couponStatus(userCouponId) shouldBe "USED"
        getOrderService(OrderQuery(orderId = orderId)).couponResult shouldBe "COMPENSATED"
        compensatedEvents(orderId) shouldBe 1
        compensationCoupons(usageId) shouldBe 1
        commandLogCount(usageId, RESTORE_SEQUENCE) shouldBe 1
    }

    @Test
    fun `쿠폰 DB 커밋 뒤 결과 발행이 실패하면 명령을 넘기지 않고 재전달해 저장된 결과를 한 번 발행하며 보상은 한 번이다`() {
        val userCouponId = issued(
            templateId = template(validDays = 1),
            userId = 1,
        )
        val (orderId, usageId) = paidOrder(userCouponId, product(20_000) to 1)
        TestClock.advance(Duration.ofDays(2))
        TopicReader(COMMANDS_TOPIC).use { commands ->
            TopicReader(RESULTS_TOPIC).use { results ->
                faultyUsageResultPublisher.failing = true
                cancelAll(orderId = orderId, fault = CancelFault.SELLER)
                relayCouponCommandsService() shouldBe 1
                val command = commands.recordsOf(orderId.toString(), count = 1).single()
                val commandId = restoreCommandId(orderId)

                eventually(RECOVERY_TIMEOUT_MILLIS) {
                    faultyUsageResultPublisher.failureCount shouldBeGreaterThanOrEqual 2
                }
                commandLogCount(usageId, RESTORE_SEQUENCE) shouldBe 1
                compensationCoupons(usageId) shouldBe 1
                usageStatus(usageId) shouldBe "COMPENSATED"
                (committedCommandOffset(command.partition()) ?: 0L) shouldBeLessThanOrEqual command.offset()
                restoreRow(orderId).status shouldBe "SENDING"
                compensatedEvents(orderId) shouldBe 0

                faultyUsageResultPublisher.failing = false
                eventually(RECOVERY_TIMEOUT_MILLIS) {
                    restoreRow(orderId).status shouldBe "DONE"
                    committedCommandOffset(command.partition()) shouldBe command.offset() + 1
                }

                commandIdsOf(results.valuesWithin(orderId.toString(), Duration.ofSeconds(1))) shouldBe
                    listOf(commandId)
                commands.valuesWithin(orderId.toString(), Duration.ofSeconds(1)) shouldBe listOf(command.value())
            }
        }
        couponStatus(userCouponId) shouldBe "USED"
        getOrderService(OrderQuery(orderId = orderId)).couponResult shouldBe "COMPENSATED"
        compensatedEvents(orderId) shouldBe 1
        compensationCoupons(usageId) shouldBe 1
        commandLogCount(usageId, RESTORE_SEQUENCE) shouldBe 1
    }

    @Test
    fun `결과 사건이 사라져도 결과 기한이 지나면 같은 명령을 다시 발행해 저장된 결과로 한 번만 반영한다`() {
        val userCouponId = issued(
            templateId = template(validDays = 1),
            userId = 1,
        )
        val (orderId, usageId) = paidOrder(userCouponId, product(20_000) to 1)
        TestClock.advance(Duration.ofDays(2))
        TopicReader(RESULTS_TOPIC).use { results ->
            whileResultsStopped {
                cancelAll(orderId = orderId, fault = CancelFault.SELLER)
                relayCouponCommandsService() shouldBe 1
                commandIdsOf(results.valuesOf(orderId.toString(), count = 1)) shouldBe
                    listOf(restoreCommandId(orderId))
                skipPendingResults()
            }
        }
        restoreRow(orderId).status shouldBe "SENDING"
        compensatedEvents(orderId) shouldBe 0

        TestClock.advance(Duration.ofSeconds(31))
        whileResultsStopped { relayCouponCommandsService() shouldBe 1 }
        restoreRow(orderId).attempts shouldBe 2
        relayAll()

        restoreRow(orderId).status shouldBe "DONE"
        getOrderService(OrderQuery(orderId = orderId)).couponResult shouldBe "COMPENSATED"
        compensatedEvents(orderId) shouldBe 1
        compensationCoupons(usageId) shouldBe 1
        commandLogCount(usageId, RESTORE_SEQUENCE) shouldBe 1
    }

    @Test
    fun `쿠폰 서비스가 죽은 동안 쌓인 명령은 중복되어도 복구되면 쿠폰 상태와 사건이 정확히 한 번씩 반영된다`() {
        val restoredCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val confirmedCouponId = issued(
            templateId = template(),
            userId = 2,
        )
        val releasedCouponId = issued(
            templateId = template(),
            userId = 3,
        )
        val restoredOrderId = orderOf(1, product(20_000) to 1)
        val confirmedOrderId = orderOf(2, product(20_000) to 1)
        val restoredUsageId = usageIdOf(
            attemptId = pay(
                orderId = restoredOrderId,
                userId = 1,
                userCouponId = restoredCouponId,
            ).attemptId!!,
            userCouponId = restoredCouponId,
        )
        val confirmedUsageId = usageIdOf(
            attemptId = pay(
                orderId = confirmedOrderId,
                userId = 2,
                userCouponId = confirmedCouponId,
            ).attemptId!!,
            userCouponId = confirmedCouponId,
        )
        cancelAll(orderId = restoredOrderId, fault = CancelFault.CUSTOMER)
        preparePaymentService(
            PreparePaymentCommand(
                orderId = orderOf(3, product(20_000) to 1),
                userId = 3,
                userCouponId = releasedCouponId,
            ),
        ).code shouldBe "READY"
        TestClock.advance(Duration.ofMinutes(16))
        expireUnpaidOrdersService()
        val rowCount = orderDatabase.sql("SELECT COUNT(*) FROM outbox").query(Int::class.java).single()
        rowCount shouldBe 4

        whileCouponStopped {
            relayCouponCommandsService() shouldBe rowCount
            outboxCount("SENDING") shouldBe rowCount
            TestClock.advance(Duration.ofSeconds(31))
            relayCouponCommandsService() shouldBe rowCount
            outboxRows().map { row -> row.third } shouldBe List(rowCount) { 2 }
            couponStatus(restoredCouponId) shouldBe "RESERVED"
        }

        eventually(RECOVERY_TIMEOUT_MILLIS) {
            outboxCount("DONE") shouldBe rowCount
        }
        couponStatus(restoredCouponId) shouldBe "ISSUED"
        couponStatus(confirmedCouponId) shouldBe "USED"
        couponStatus(releasedCouponId) shouldBe "ISSUED"
        commandLogCount(restoredUsageId, CONFIRM_SEQUENCE) shouldBe 1
        commandLogCount(restoredUsageId, RESTORE_SEQUENCE) shouldBe 1
        commandLogCount(confirmedUsageId, CONFIRM_SEQUENCE) shouldBe 1
        getOrderService(OrderQuery(orderId = restoredOrderId)).couponResult shouldBe "RESTORED"
        compensatedEvents(restoredOrderId) shouldBe 0
    }

    private fun cancelAll(
        orderId: Long,
        fault: CancelFault,
    ) {
        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                quantities = null,
                fault = fault,
            ),
        )
    }

    private fun usageIdOf(
        attemptId: String,
        userCouponId: Long,
    ): String {
        return "${attemptId}_$userCouponId"
    }

    private fun outboxRowsOf(orderId: Long): List<Row> {
        return orderDatabase
            .sql("SELECT command, status, attempts, last_result FROM outbox WHERE order_id = ? ORDER BY id")
            .param(orderId)
            .query { resultSet, _ ->
                Row(
                    command = resultSet.getString(1),
                    status = resultSet.getString(2),
                    attempts = resultSet.getInt(3),
                    lastResult = resultSet.getString(4),
                )
            }.list()
    }

    private fun committedCommandOffset(partition: Int): Long? {
        return AdminClient.create(mapOf<String, Any>("bootstrap.servers" to Env.kafka.bootstrapServers)).use { admin ->
            admin
                .listConsumerGroupOffsets(COMMANDS_GROUP)
                .partitionsToOffsetAndMetadata()
                .get()[TopicPartition(COMMANDS_TOPIC, partition)]
                ?.offset()
        }
    }

    private fun restoreCommandId(orderId: Long): Long {
        return orderDatabase
            .sql("SELECT id FROM outbox WHERE order_id = ? AND command = 'restore'")
            .param(orderId)
            .query(Long::class.java)
            .single()
    }

    private fun commandIdsOf(bodies: List<String>): List<Long> {
        return bodies.map { body -> objectMapper.readTree(body)["commandId"].asLong() }
    }

    private fun restoreRow(orderId: Long): Row {
        return outboxRowsOf(orderId).single { row -> row.command == "restore" }
    }

    private fun compensatedEvents(orderId: Long): Int {
        return orderDatabase
            .sql("SELECT COUNT(*) FROM order_events WHERE order_id = ? AND type = 'COUPON_COMPENSATED'")
            .param(orderId)
            .query(Int::class.java)
            .single()
    }

    private fun compensationCoupons(usageId: String): Int {
        return Env.couponDatabase
            .sql("SELECT COUNT(*) FROM user_coupons WHERE source_usage_id = ?")
            .param(usageId)
            .query(Int::class.java)
            .single()
    }

    private fun commandLogCount(
        usageId: String,
        sequence: Int,
    ): Int {
        return Env.couponDatabase
            .sql("SELECT COUNT(*) FROM coupon_usage_commands WHERE usage_id = ? AND seq = ?")
            .params(usageId, sequence)
            .query(Int::class.java)
            .single()
    }

    companion object {
        private const val COMMANDS_TOPIC = "coupon-usage-commands"
        private const val RESULTS_TOPIC = "coupon-usage-results"
        private const val COMMANDS_GROUP = "coupon-usage"
        private const val CONFIRM_SEQUENCE = 2
        private const val RESTORE_SEQUENCE = 3
        private const val RECOVERY_TIMEOUT_MILLIS = 60_000L
    }
}
