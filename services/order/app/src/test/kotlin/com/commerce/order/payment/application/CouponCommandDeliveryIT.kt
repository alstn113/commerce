package com.commerce.order.payment.application

import com.commerce.order.CouponSimulator
import com.commerce.order.OrderIntegrationTest
import com.commerce.order.cancel.application.dto.CancelOrderCommand
import com.commerce.order.common.domain.CancelFault
import com.commerce.order.ordering.application.dto.OrderQuery
import com.commerce.order.outbox.domain.CouponCommandType
import com.commerce.support.Containers
import com.commerce.support.KafkaSupport
import com.commerce.support.MessageSignature
import com.commerce.support.TestClock
import com.commerce.support.TopicReader
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Duration

class CouponCommandDeliveryIT : OrderIntegrationTest() {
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
        pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).code shouldBe "PAID"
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
        CouponSimulator.compensationCouponIds().size shouldBe 1
    }

    @Test
    fun `소비 직후 재전송처럼 같은 명령을 한 번 더 받아도 쿠폰 상태 변경과 주문 후속 처리는 한 번이고 닫힌 행은 그대로다`() {
        val userCouponId = issued(
            templateId = template(validDays = 1),
            userId = 1,
        )
        val (orderId) = paidOrder(userCouponId, product(20_000) to 1)
        TestClock.advance(Duration.ofDays(2))
        TopicReader(Containers.kafka.bootstrapServers, COMMANDS_TOPIC).use { commands ->
            TopicReader(Containers.kafka.bootstrapServers, RESULTS_TOPIC).use { results ->
                cancelAll(orderId = orderId, fault = CancelFault.SELLER)
                relayAll()
                val published = commands.recordsOf(orderId.toString(), count = 1).single()
                val commandId = restoreCommandId(orderId)
                commandIdsOf(results.valuesOf(orderId.toString(), count = 1)) shouldBe listOf(commandId)
                val closed = restoreRow(orderId)
                closed.status shouldBe "DONE"
                compensatedEvents(orderId) shouldBe 1

                KafkaSupport.send(
                    topic = COMMANDS_TOPIC,
                    key = published.key(),
                    value = published.value(),
                    headers = mapOf(
                        MessageSignature.HEADER to String(
                            checkNotNull(published.headers().lastHeader(MessageSignature.HEADER)).value(),
                        ),
                    ),
                )
                commandIdsOf(results.valuesOf(orderId.toString(), count = 2)) shouldBe listOf(commandId, commandId)
                awaitResultsProcessed(orderId)

                restoreRow(orderId) shouldBe closed
            }
        }
        couponStatus(userCouponId) shouldBe "USED"
        getOrderService(OrderQuery(orderId = orderId)).couponResult shouldBe "COMPENSATED"
        compensatedEvents(orderId) shouldBe 1
        CouponSimulator.compensationCouponIds().size shouldBe 1
    }

    @Test
    fun `결과 사건이 사라져도 결과 기한이 지나면 같은 명령을 다시 발행해 저장된 결과로 한 번만 반영한다`() {
        val userCouponId = issued(
            templateId = template(validDays = 1),
            userId = 1,
        )
        val (orderId, usageId) = paidOrder(userCouponId, product(20_000) to 1)
        TestClock.advance(Duration.ofDays(2))
        CouponSimulator.loseResults(1)
        cancelAll(orderId = orderId, fault = CancelFault.SELLER)
        relayCouponCommandsService() shouldBe 1
        eventually { CouponSimulator.usageStatus(usageId) shouldBe "COMPENSATED" }
        restoreRow(orderId).status shouldBe "SENDING"
        compensatedEvents(orderId) shouldBe 0

        TestClock.advance(Duration.ofSeconds(31))
        relayCouponCommandsService() shouldBe 1
        restoreRow(orderId).attempts shouldBe 2
        relayAll()

        restoreRow(orderId).status shouldBe "DONE"
        getOrderService(OrderQuery(orderId = orderId)).couponResult shouldBe "COMPENSATED"
        compensatedEvents(orderId) shouldBe 1
        CouponSimulator.compensationCouponIds().size shouldBe 1
    }

    private fun cancelAll(orderId: Long, fault: CancelFault) {
        cancelOrderService(
            CancelOrderCommand(
                orderId = orderId,
                userId = 1,
                quantities = null,
                fault = fault,
            ),
        )
    }

    private fun outboxRowsOf(orderId: Long): List<Row> {
        return orderDatabase
            .sql("SELECT command, status, attempts, last_result FROM coupon_commands WHERE order_id = ? ORDER BY id")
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

    private fun restoreCommandId(orderId: Long): Long {
        return orderDatabase
            .sql("SELECT id FROM coupon_commands WHERE order_id = ? AND command = 'restore'")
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
        return orderEventData(orderId, "COUPON_COMPENSATED").size
    }

    companion object {
        private const val COMMANDS_TOPIC = "coupon-usage-commands"
        private const val RESULTS_TOPIC = "coupon-usage-results"
    }
}
