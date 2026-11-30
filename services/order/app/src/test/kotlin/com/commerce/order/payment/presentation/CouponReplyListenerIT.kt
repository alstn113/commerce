package com.commerce.order.payment.presentation

import com.commerce.order.OrderIntegrationTest
import com.commerce.order.cancel.application.dto.CancelOrderCommand
import com.commerce.order.common.domain.CancelFault
import com.commerce.order.ordering.application.dto.OrderQuery
import com.commerce.support.Containers
import com.commerce.support.Contracts
import com.commerce.support.TopicReader
import com.commerce.support.eventually
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import tools.jackson.databind.node.ObjectNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Duration

class CouponReplyListenerIT : OrderIntegrationTest() {
    private val objectMapper = jacksonObjectMapper()

    private data class Row(
        val status: String,
        val attempts: Int,
        val lastResult: String?,
        val leaseToken: String?,
    )

    private data class Target(val orderId: Long, val usageId: String, val rowId: Long)

    @Test
    fun `다시 보내라는 결과는 보낸 행을 대기로 돌리고 그 뒤의 최종 결과는 대기 행도 닫는다`() {
        val id = sendingRow()

        sendUsageResult(ORDER_ID, result(id, "CONFIRM", "RETRY", "CONFIRM_PENDING"))
        eventually {
            rowOf(id).status shouldBe "PENDING"
        }
        rowOf(id).lastResult shouldBe "RETRY CONFIRM_PENDING"
        rowOf(id).attempts shouldBe 0

        sendUsageResult(ORDER_ID, result(id, "CONFIRM", "DONE", "CONFIRMED"))
        eventually {
            rowOf(id).status shouldBe "DONE"
        }
    }

    @Test
    fun `최종 결과로 닫힌 행은 늦게 온 다시 보내라는 결과로 다시 열리지 않는다`() {
        val id = sendingRow()
        sendUsageResult(ORDER_ID, result(id, "CONFIRM", "DONE", "CONFIRMED"))
        eventually {
            rowOf(id).status shouldBe "DONE"
        }
        val closed = rowOf(id)

        sendUsageResult(ORDER_ID, result(id, "CONFIRM", "RETRY", "CONFIRM_PENDING"))
        awaitResultsProcessed(ORDER_ID)

        rowOf(id) shouldBe closed
    }

    @Test
    fun `닫힌 행은 어떤 결과가 와도 바뀌지 않고 후속 처리도 하지 않는다`() {
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val (orderId, usageId) = paidOrder(userCouponId, product(20_000) to 1)
        val doneId = outboxIdOf(orderId, "confirm")
        val failedId = insertOutboxRow(
            orderId = orderId,
            command = "release",
            usageId = usageId,
            status = "FAILED",
        )
        val doneRow = rowOf(doneId)
        val failedRow = rowOf(failedId)

        listOf(
            result(doneId, "CONFIRM", "UNPROCESSABLE", "AMOUNT_MISMATCH", orderId, usageId),
            result(doneId, "CONFIRM", "RETRY", "CONFIRM_PENDING", orderId, usageId),
            result(failedId, "RELEASE", "DONE", "RELEASED", orderId, usageId),
            result(failedId, "RELEASE", "RETRY", "CONFIRM_PENDING", orderId, usageId),
        ).forEach { body -> sendUsageResult(orderId, body) }
        awaitResultsProcessed(orderId)

        rowOf(doneId) shouldBe doneRow
        rowOf(failedId) shouldBe failedRow
        orderStatus(orderId) shouldBe "PAID"
    }

    @Test
    fun `행과 주문 사용 식별자나 명령이 다른 결과는 행을 건드리지 않고 버린다`() {
        val id = sendingRow()
        val before = rowOf(id)

        sendUsageResult(ORDER_ID, result(id, "CONFIRM", "DONE", "CONFIRMED", usageId = "other_usage"))
        sendUsageResult(ORDER_ID, result(id, "RELEASE", "DONE", "RELEASED"))
        sendUsageResult(OTHER_ORDER_ID, result(id, "CONFIRM", "DONE", "CONFIRMED", orderId = OTHER_ORDER_ID))
        sendUsageResult(ORDER_ID, result(id + 100, "CONFIRM", "DONE", "CONFIRMED"))
        awaitResultsProcessed(ORDER_ID)
        awaitResultsProcessed(OTHER_ORDER_ID)

        rowOf(id) shouldBe before
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
        strings = [
            "CONFIRM-CONFIRMED",
            "CONFIRM-AMOUNT_MISMATCH",
            "RELEASE-RELEASED",
            "RESTORE-RESTORED",
            "RESTORE-COMPENSATED",
            "RESTORE-CONFIRM_PENDING",
        ],
    )
    fun `쿠폰이 보내는 결과 fixture는 행과 주문과 시도에 기존과 같은 후속 처리로 반영된다`(fixture: String) {
        val target = targetOf(fixture)

        sendUsageResult(target.orderId, fixtureResult(fixture, target))

        eventually {
            rowOf(target.rowId).status shouldBe
                when (fixture) {
                    "CONFIRM-AMOUNT_MISMATCH" -> "FAILED"
                    "RESTORE-CONFIRM_PENDING" -> "PENDING"
                    else -> "DONE"
                }
        }
        when (fixture) {
            "CONFIRM-AMOUNT_MISMATCH" -> orderStatus(target.orderId) shouldBe "HOLD"

            "RELEASE-RELEASED" -> attempts(target.orderId).single().status shouldBe "CLOSED"

            "RESTORE-RESTORED" ->
                getOrderService(OrderQuery(orderId = target.orderId)).couponResult shouldBe "RESTORED"

            "RESTORE-COMPENSATED" -> {
                getOrderService(OrderQuery(orderId = target.orderId)).couponResult shouldBe "COMPENSATED"
                compensatedEventPayloads(target.orderId) shouldBe
                    listOf("""{"couponId":42,"expiresAt":"2026-12-03T03:00:00Z"}""")
            }

            "RESTORE-CONFIRM_PENDING" ->
                getOrderService(OrderQuery(orderId = target.orderId)).couponResult shouldBe null

            else -> orderStatus(target.orderId) shouldBe "PAID"
        }
    }

    @Test
    fun `대기로 돌아간 복원 행에 보상 결과가 와도 반영하고 같은 결과가 또 와도 후속 처리는 한 번이다`() {
        val target = targetOf("RESTORE-COMPENSATED")
        rowOf(target.rowId).status shouldBe "SENDING"
        orderDatabase.sql("UPDATE coupon_commands SET status = 'PENDING' WHERE id = ?").param(target.rowId).update()
        val body = fixtureResult("RESTORE-COMPENSATED", target)

        sendUsageResult(target.orderId, body)
        eventually {
            rowOf(target.rowId).status shouldBe "DONE"
        }
        sendUsageResult(target.orderId, body)
        awaitResultsProcessed(target.orderId)

        getOrderService(OrderQuery(orderId = target.orderId)).couponResult shouldBe "COMPENSATED"
        compensatedEventPayloads(target.orderId).size shouldBe 1
    }

    @Test
    fun `해제가 최종 거절되면 행을 실패로 닫고 시도를 사람이 볼 상태로 옮긴다`() {
        val target = targetOf("RELEASE-RELEASED")

        sendUsageResult(
            orderId = target.orderId,
            body = result(target.rowId, "RELEASE", "CONFLICT", "ALREADY_CONFIRMED", target.orderId, target.usageId),
        )

        eventually {
            rowOf(target.rowId).status shouldBe "FAILED"
        }
        attempts(target.orderId).single().status shouldBe "MANUAL_REVIEW"
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(
        strings = [
            "보상인데 보상 쿠폰 id가 없음",
            "보상인데 만료 시각이 없음",
            "보상인데 만료 시각을 읽을 수 없음",
            "복원 결과가 아닌 outcome",
            "알 수 없는 kind",
            "알 수 없는 type",
            "지원하지 않는 schemaVersion",
            "필수 필드 없음",
        ],
    )
    fun `내용이 잘못된 결과는 재시도 없이 DLT로 가고 행과 주문은 그대로이며 뒤의 결과는 처리한다`(case: String) {
        val target = targetOf("RESTORE-COMPENSATED")
        val before = rowOf(target.rowId)
        val node = objectMapper.readTree(fixtureResult("RESTORE-COMPENSATED", target)) as ObjectNode
        when (case) {
            "보상인데 보상 쿠폰 id가 없음" -> node.remove("compensationCouponId")
            "보상인데 만료 시각이 없음" -> node.remove("expiresAt")
            "보상인데 만료 시각을 읽을 수 없음" -> node.put("expiresAt", "내일")
            "복원 결과가 아닌 outcome" -> node.put("outcome", "CONFIRMED")
            "알 수 없는 kind" -> node.put("kind", "MAYBE")
            "알 수 없는 type" -> node.put("type", "EXPIRE")
            "지원하지 않는 schemaVersion" -> node.put("schemaVersion", 2)
            else -> node.remove("commandId")
        }
        val body = objectMapper.writeValueAsString(node)

        expectDeadLetter(target.orderId, body)

        rowOf(target.rowId) shouldBe before
        getOrderService(OrderQuery(orderId = target.orderId)).couponResult shouldBe null
        compensatedEventPayloads(target.orderId) shouldBe emptyList()
    }

    @Test
    fun `읽을 수 없는 JSON은 재시도 없이 DLT로 가고 뒤의 결과는 처리한다`() {
        expectDeadLetter(ORDER_ID, "{깨진 JSON")
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = ["서명 헤더 없음", "본문을 바꾼 결과에 옛 서명", "다른 토큰으로 만든 서명", "다른 키로 만든 서명"])
    fun `서명이 없거나 틀린 결과는 재시도 없이 DLT로 가고 행은 그대로다`(case: String) {
        val id = sendingRow()
        val before = rowOf(id)
        val body = result(id, "CONFIRM", "DONE", "CONFIRMED")
        val signature = when (case) {
            "서명 헤더 없음" -> null
            "본문을 바꾼 결과에 옛 서명" -> usageResultSignature(ORDER_ID, result(id, "CONFIRM", "DONE", "CONFIRMED_"))
            "다른 토큰으로 만든 서명" -> usageResultSignature(ORDER_ID, body, secret = "other-token")
            else -> usageResultSignature(ORDER_ID + 1, body)
        }

        expectDeadLetter(ORDER_ID, body, signature = signature)

        rowOf(id) shouldBe before
    }

    private fun expectDeadLetter(
        orderId: Long,
        body: String,
        signature: String? = usageResultSignature(orderId, body),
    ) {
        TopicReader(Containers.kafka.bootstrapServers, DEAD_LETTER_TOPIC).use { deadLetters ->
            sendUsageResult(
                orderId = orderId,
                body = body,
                signature = signature,
            )

            deadLetters.valuesOf(orderId.toString(), count = 1) shouldBe listOf(body)
            deadLetters.valuesWithin(orderId.toString(), Duration.ofSeconds(1)).size shouldBe 1
        }
        awaitResultsProcessed(orderId)
    }

    private fun targetOf(fixture: String): Target {
        val orderId = orderOf(1, product(20_000) to 1)
        val userCouponId = issued(
            templateId = template(),
            userId = 1,
        )
        val attemptId = pay(
            orderId = orderId,
            userId = 1,
            userCouponId = userCouponId,
        ).attemptId!!
        val usageId = "${attemptId}_$userCouponId"
        val rowId = when (fixture.substringBefore('-')) {
            "CONFIRM" -> outboxIdOf(orderId, "confirm")

            "RELEASE" -> releaseRowId(orderId, usageId, attemptId)

            else -> {
                cancelOrderService(
                    CancelOrderCommand(
                        orderId = orderId,
                        userId = 1,
                        quantities = null,
                        fault = CancelFault.CUSTOMER,
                    ),
                )
                outboxIdOf(orderId, "restore")
            }
        }
        orderDatabase.sql("UPDATE coupon_commands SET status = 'SENDING' WHERE id = ?").param(rowId).update()
        return Target(
            orderId = orderId,
            usageId = usageId,
            rowId = rowId,
        )
    }

    private fun releaseRowId(orderId: Long, usageId: String, attemptId: String): Long {
        orderDatabase
            .sql("UPDATE payment_attempts SET status = 'RELEASING' WHERE id = ?")
            .param(attemptId)
            .update()
        return insertOutboxRow(
            orderId = orderId,
            command = "release",
            usageId = usageId,
            status = "SENDING",
        )
    }

    private fun sendingRow(): Long {
        return insertOutboxRow(
            orderId = ORDER_ID,
            command = "confirm",
            usageId = USAGE_ID,
            status = "SENDING",
        )
    }

    private fun result(
        commandId: Long,
        type: String,
        kind: String,
        outcome: String,
        orderId: Long = ORDER_ID,
        usageId: String = USAGE_ID,
    ): String {
        return usageResult(
            commandId = commandId,
            orderId = orderId,
            usageId = usageId,
            type = type,
            kind = kind,
            outcome = outcome,
        )
    }

    private fun fixtureResult(fixture: String, target: Target): String {
        val node = objectMapper.readTree(Contracts.fixture("coupon-usage-results/v1/$fixture.json")) as ObjectNode
        node.put("commandId", target.rowId)
        node.put("orderId", target.orderId)
        node.put("usageId", target.usageId)
        return objectMapper.writeValueAsString(node)
    }

    private fun rowOf(id: Long): Row {
        return orderDatabase
            .sql("SELECT status, attempts, last_result, lease_token FROM coupon_commands WHERE id = ?")
            .param(id)
            .query { resultSet, _ ->
                Row(
                    status = resultSet.getString(1),
                    attempts = resultSet.getInt(2),
                    lastResult = resultSet.getString(3),
                    leaseToken = resultSet.getString(4),
                )
            }.single()
    }

    private fun outboxIdOf(orderId: Long, command: String): Long {
        return orderDatabase
            .sql("SELECT id FROM coupon_commands WHERE order_id = ? AND command = ?")
            .params(orderId, command)
            .query(Long::class.java)
            .single()
    }

    private fun compensatedEventPayloads(orderId: Long): List<String> {
        return orderDatabase
            .sql("SELECT payload FROM order_events WHERE order_id = ? AND type = 'COUPON_COMPENSATED'")
            .param(orderId)
            .query { resultSet, _ -> objectMapper.readTree(resultSet.getString(1))["data"].toString() }
            .list()
    }

    companion object {
        private const val ORDER_ID = 7L
        private const val OTHER_ORDER_ID = 8L
        private const val USAGE_ID = "usage_1"
        private const val DEAD_LETTER_TOPIC = "coupon-usage-results.DLT"
    }
}
