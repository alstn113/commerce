package com.commerce.coupon.usage.presentation

import com.commerce.coupon.CouponIntegrationTest
import com.commerce.coupon.usage.domain.CommandSequence
import com.commerce.support.Containers
import com.commerce.support.Contracts
import com.commerce.support.HttpResult
import com.commerce.support.KafkaSupport
import com.commerce.support.TestClock
import com.commerce.support.eventually
import io.kotest.matchers.ints.shouldBeGreaterThanOrEqual
import io.kotest.matchers.longs.shouldBeLessThanOrEqual
import io.kotest.matchers.shouldBe
import org.apache.kafka.clients.admin.AdminClient
import org.apache.kafka.common.TopicPartition
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource
import tools.jackson.databind.JsonNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicLong

class UsageCommandListenerIT : CouponIntegrationTest() {
    private val objectMapper = jacksonObjectMapper()

    private data class Reserved(val userCouponId: Long, val usageId: String)

    @Test
    fun `CONFIRM 명령을 소비하면 쿠폰을 사용 확정하고 DONE 결과를 발행한다`() {
        val orderId = nextOrderId()
        val reserved = reserve(orderId)
        topicReader(RESULTS_TOPIC).use { results ->
            send(orderId, commandOf("CONFIRM", orderId, reserved))

            val published = results.valuesOf(orderId.toString(), count = 1)

            published.map { body -> objectMapper.readTree(body) } shouldBe
                listOf(expectedResult("CONFIRM-CONFIRMED", orderId, reserved))
        }
        couponStatus(reserved.userCouponId) shouldBe "USED"
        usageStatus(reserved.usageId) shouldBe "CONFIRMED"
    }

    @Test
    fun `RELEASE 명령을 소비하면 예약을 풀고 DONE 결과를 발행한다`() {
        val orderId = nextOrderId()
        val reserved = reserve(orderId)
        topicReader(RESULTS_TOPIC).use { results ->
            send(orderId, commandOf("RELEASE", orderId, reserved))

            val published = results.valuesOf(orderId.toString(), count = 1)

            published.map { body -> objectMapper.readTree(body) } shouldBe
                listOf(expectedResult("RELEASE-RELEASED", orderId, reserved))
        }
        couponStatus(reserved.userCouponId) shouldBe "ISSUED"
        usageStatus(reserved.usageId) shouldBe "RELEASED"
    }

    @Test
    fun `같은 CONFIRM 명령을 두 번 받으면 상태는 한 번만 바꾸고 같은 결과를 두 번 발행한다`() {
        val orderId = nextOrderId()
        val reserved = reserve(orderId)
        val command = commandOf("CONFIRM", orderId, reserved)
        topicReader(RESULTS_TOPIC).use { results ->
            send(orderId, command)
            results.valuesOf(orderId.toString(), count = 1)
            val updatedAt = usageUpdatedAt(reserved.usageId)
            TestClock.advance(Duration.ofHours(1))

            send(orderId, command)
            val published = results.valuesOf(orderId.toString(), count = 2)

            published.map { body -> objectMapper.readTree(body) } shouldBe
                List(2) { expectedResult("CONFIRM-CONFIRMED", orderId, reserved) }
            results.valuesWithin(orderId.toString(), Duration.ofSeconds(1)).size shouldBe 2
            usageUpdatedAt(reserved.usageId) shouldBe updatedAt
        }
        couponStatus(reserved.userCouponId) shouldBe "USED"
    }

    @Test
    fun `RESTORE가 CONFIRM보다 먼저 오면 RETRY를 발행하고 상태를 바꾸지 않으며 확정 뒤 다시 받으면 복원한다`() {
        val orderId = nextOrderId()
        val reserved = reserve(orderId)
        val restore = commandOf("RESTORE", orderId, reserved)
        topicReader(RESULTS_TOPIC).use { results ->
            send(orderId, restore)
            val early = results.valuesOf(orderId.toString(), count = 1)

            early.map { body -> objectMapper.readTree(body) } shouldBe
                listOf(expectedResult("RESTORE-CONFIRM_PENDING", orderId, reserved))
            couponStatus(reserved.userCouponId) shouldBe "RESERVED"
            usageStatus(reserved.usageId) shouldBe "RESERVED"
            commandLogCount(reserved.usageId, CommandSequence.FINISH) shouldBe 0

            send(orderId, commandOf("CONFIRM", orderId, reserved))
            results.valuesOf(orderId.toString(), count = 2)
            send(orderId, restore)
            val published = results.valuesOf(orderId.toString(), count = 3)

            published.map { body -> objectMapper.readTree(body) } shouldBe
                listOf(
                    expectedResult("RESTORE-CONFIRM_PENDING", orderId, reserved),
                    expectedResult("CONFIRM-CONFIRMED", orderId, reserved),
                    expectedResult("RESTORE-RESTORED", orderId, reserved),
                )
        }
        couponStatus(reserved.userCouponId) shouldBe "ISSUED"
        usageStatus(reserved.usageId) shouldBe "RESTORED"
    }

    @Test
    fun `같은 순번에 다른 본문이 오면 IDEMPOTENCY_MISMATCH를 발행하고 상태를 바꾸지 않는다`() {
        val orderId = nextOrderId()
        val reserved = reserve(orderId)
        topicReader(RESULTS_TOPIC).use { results ->
            send(orderId, commandOf("CONFIRM", orderId, reserved))
            results.valuesOf(orderId.toString(), count = 1)

            send(orderId, confirmOf(orderId, reserved, discountAmount = 2999))
            val published = results.valuesOf(orderId.toString(), count = 2)

            val rejected = objectMapper.readTree(published.last())
            rejected["kind"].asString() shouldBe "UNPROCESSABLE"
            rejected["outcome"].asString() shouldBe "IDEMPOTENCY_MISMATCH"
        }
        couponStatus(reserved.userCouponId) shouldBe "USED"
        usageStatus(reserved.usageId) shouldBe "CONFIRMED"
    }

    @Test
    fun `예약과 다른 금액의 CONFIRM은 AMOUNT_MISMATCH를 발행하고 쿠폰을 쓰지 않는다`() {
        val orderId = nextOrderId()
        val reserved = reserve(orderId)
        topicReader(RESULTS_TOPIC).use { results ->
            send(orderId, confirmOf(orderId, reserved, discountAmount = 2999))

            val published = results.valuesOf(orderId.toString(), count = 1)

            published.map { body -> objectMapper.readTree(body) } shouldBe
                listOf(expectedResult("CONFIRM-AMOUNT_MISMATCH", orderId, reserved))
        }
        couponStatus(reserved.userCouponId) shouldBe "RESERVED"
        usageStatus(reserved.usageId) shouldBe "CONFIRM_REJECTED"
    }

    @Test
    fun `판매자 책임 취소가 쿠폰 만료 뒤면 보상 쿠폰을 발급하고 COMPENSATED 결과에 쿠폰 id와 만료를 싣는다`() {
        val orderId = nextOrderId()
        val reserved = reserve(orderId)
        topicReader(RESULTS_TOPIC).use { results ->
            send(orderId, commandOf("CONFIRM", orderId, reserved))
            results.valuesOf(orderId.toString(), count = 1)

            send(orderId, commandOf("RESTORE-SELLER", orderId, reserved))
            val published = results.valuesOf(orderId.toString(), count = 2)

            val compensationCouponId = compensationCouponId(reserved.usageId)
            objectMapper.readTree(published.last()) shouldBe
                expectedResult("RESTORE-COMPENSATED", orderId, reserved, compensationCouponId)
            couponStatus(compensationCouponId) shouldBe "ISSUED"
        }
        couponStatus(reserved.userCouponId) shouldBe "USED"
        usageStatus(reserved.usageId) shouldBe "COMPENSATED"
    }

    @Test
    fun `쿠폰 DB 커밋 뒤 결과 발행이 실패하면 명령을 넘기지 않고 재전달해 저장된 결과를 한 번 발행하며 보상은 한 번이다`() {
        val orderId = nextOrderId()
        val reserved = reserve(orderId)
        topicReader(RESULTS_TOPIC).use { results ->
            send(orderId, commandOf("CONFIRM", orderId, reserved))
            results.valuesOf(orderId.toString(), count = 1)
            topicReader(COMMANDS_TOPIC).use { commands ->
                faultyUsageResultPublisher.failing = true
                send(orderId, commandOf("RESTORE-SELLER", orderId, reserved))
                val restore = commands.recordsOf(orderId.toString(), count = 1).single()

                eventually(RECOVERY_TIMEOUT_MILLIS) {
                    faultyUsageResultPublisher.failureCount shouldBeGreaterThanOrEqual 2
                }
                commandLogCount(reserved.usageId, CommandSequence.FINISH) shouldBe 1
                compensationCouponCount(reserved.usageId) shouldBe 1
                usageStatus(reserved.usageId) shouldBe "COMPENSATED"
                (committedCommandOffset(restore.partition()) ?: 0L) shouldBeLessThanOrEqual restore.offset()

                faultyUsageResultPublisher.failing = false
                eventually(RECOVERY_TIMEOUT_MILLIS) {
                    committedCommandOffset(restore.partition()) shouldBe restore.offset() + 1
                }

                val published = results.valuesWithin(orderId.toString(), Duration.ofSeconds(1))
                published.size shouldBe 2
                objectMapper.readTree(published.last()) shouldBe
                    expectedResult(
                        "RESTORE-COMPENSATED",
                        orderId,
                        reserved,
                        compensationCouponId(reserved.usageId),
                    )
                commands.valuesWithin(orderId.toString(), Duration.ofSeconds(1)) shouldBe listOf(restore.value())
            }
        }
        commandLogCount(reserved.usageId, CommandSequence.FINISH) shouldBe 1
        compensationCouponCount(reserved.usageId) shouldBe 1
    }

    @ParameterizedTest(name = "{argumentSetName}")
    @MethodSource("unreadableCommands")
    fun `읽을 수 없는 명령은 재시도 없이 DLT로 가고 결과와 상태 변경이 없으며 뒤의 명령은 처리한다`(body: String) {
        val orderId = nextOrderId()
        val reserved = reserve(orderId)
        topicReader(DEAD_LETTER_TOPIC).use { deadLetters ->
            topicReader(RESULTS_TOPIC).use { results ->
                send(orderId, body)

                deadLetters.valuesOf(orderId.toString(), count = 1) shouldBe listOf(body)
                results.valuesWithin(orderId.toString(), Duration.ofSeconds(1)) shouldBe emptyList()
                couponStatus(reserved.userCouponId) shouldBe "RESERVED"

                send(orderId, commandOf("CONFIRM", orderId, reserved))
                results.valuesOf(orderId.toString(), count = 1).size shouldBe 1
            }
        }
        couponStatus(reserved.userCouponId) shouldBe "USED"
    }

    @Test
    fun `해제가 먼저 도착한 시도의 늦은 예약은 묘비 때문에 409 USAGE_CLOSED로 거절한다`() {
        val orderId = nextOrderId()
        val userCouponId = issued(template(), 1)
        topicReader(RESULTS_TOPIC).use { results ->
            send(orderId, commandOf("RELEASE", orderId, Reserved(userCouponId, "attempt-${orderId}_$userCouponId")))
            results.valuesOf(orderId.toString(), count = 1)
        }

        val late = reserveRequest(userCouponId, orderId)

        late.status shouldBe 409
        late.map["code"] shouldBe "USAGE_CLOSED"
        couponStatus(userCouponId) shouldBe "ISSUED"
    }

    @Test
    fun `이미 확정된 사용 건의 RELEASE는 ALREADY_CONFIRMED를 발행하고 쿠폰은 사용 상태 그대로다`() {
        val orderId = nextOrderId()
        val reserved = reserve(orderId)
        topicReader(RESULTS_TOPIC).use { results ->
            send(orderId, commandOf("CONFIRM", orderId, reserved))
            results.valuesOf(orderId.toString(), count = 1)

            send(orderId, commandOf("RELEASE", orderId, reserved))
            val published = results.valuesOf(orderId.toString(), count = 2)

            objectMapper.readTree(published.last())["outcome"].asString() shouldBe "ALREADY_CONFIRMED"
        }
        couponStatus(reserved.userCouponId) shouldBe "USED"
    }

    @Test
    fun `쿠폰이 이미 만료됐으면 고객 책임 RESTORE는 NOT_RESTORED를 발행하고 쿠폰은 사용 상태 그대로다`() {
        val orderId = nextOrderId()
        val reserved = reserve(orderId, template(validDays = 1))
        val restore = commandOf("RESTORE", orderId, reserved)
            .replace(FIXTURE_CANCEL_COMPLETED_AT, TestClock.instant().plus(Duration.ofDays(2)).toString())
        topicReader(RESULTS_TOPIC).use { results ->
            send(orderId, commandOf("CONFIRM", orderId, reserved))
            results.valuesOf(orderId.toString(), count = 1)

            send(orderId, restore)
            val published = results.valuesOf(orderId.toString(), count = 2)

            objectMapper.readTree(published.last())["outcome"].asString() shouldBe "NOT_RESTORED"
        }
        usageStatus(reserved.usageId) shouldBe "NOT_RESTORED"
        couponStatus(reserved.userCouponId) shouldBe "USED"
    }

    @Test
    fun `없는 사용 건의 CONFIRM은 USAGE_NOT_FOUND, 규칙과 다른 usageId의 RELEASE는 BAD_USAGE_ID를 발행하고 아무것도 바꾸지 않는다`() {
        val orderId = nextOrderId()
        val reserved = reserve(orderId)
        topicReader(RESULTS_TOPIC).use { results ->
            send(orderId, commandOf("CONFIRM", orderId, Reserved(reserved.userCouponId, "attempt-9_9")))
            send(orderId, commandOf("RELEASE", orderId, Reserved(reserved.userCouponId, "a_0${reserved.userCouponId}")))

            val outcomes = results
                .valuesOf(orderId.toString(), count = 2)
                .map { body -> objectMapper.readTree(body)["outcome"].asString() }

            outcomes shouldBe listOf("USAGE_NOT_FOUND", "BAD_USAGE_ID")
        }
        couponStatus(reserved.userCouponId) shouldBe "RESERVED"
        usageStatus(reserved.usageId) shouldBe "RESERVED"
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("sharedScenarios")
    fun `order 시험의 시뮬레이터가 쓰는 시나리오 파일을 실제 쿠폰도 같은 결과 fixture로 답한다`(name: String, steps: JsonNode) {
        val orderId = nextOrderId()
        val reserved = reserve(orderId)
        topicReader(RESULTS_TOPIC).use { results ->
            steps.forEachIndexed { index, step ->
                val command = step["discountAmount"]
                    ?.let { amount -> confirmOf(orderId, reserved, amount.asLong()) }
                    ?: commandOf(step["command"].asString(), orderId, reserved)

                send(orderId, command)
                val published = results.valuesOf(orderId.toString(), count = index + 1)

                objectMapper.readTree(published.last()) shouldBe
                    expectedResult(step["result"].asString(), orderId, reserved)
            }
        }
    }

    @Test
    fun `쿠폰 DB가 잠깐 안 되면 결과 없이 재시도하고 복구되면 처리해 발행한다`() {
        val orderId = nextOrderId()
        val reserved = reserve(orderId)
        topicReader(RESULTS_TOPIC).use { results ->
            topicReader(DEAD_LETTER_TOPIC).use { deadLetters ->
                couponDatabase.sql("RENAME TABLE coupon_usages TO coupon_usages_down").update()
                try {
                    send(orderId, commandOf("CONFIRM", orderId, reserved))

                    results.valuesWithin(orderId.toString(), Duration.ofSeconds(3)) shouldBe emptyList()
                } finally {
                    couponDatabase.sql("RENAME TABLE coupon_usages_down TO coupon_usages").update()
                }

                val published = results.valuesOf(orderId.toString(), count = 1)

                published.map { body -> objectMapper.readTree(body) } shouldBe
                    listOf(expectedResult("CONFIRM-CONFIRMED", orderId, reserved))
                deadLetters.valuesWithin(orderId.toString(), Duration.ofSeconds(1)) shouldBe emptyList()
            }
        }
        couponStatus(reserved.userCouponId) shouldBe "USED"
    }

    @Test
    fun `쿠폰은 명령 토픽과 결과 토픽과 명령 DLT를 파티션 3개로 선언한다`() {
        AdminClient.create(mapOf<String, Any>("bootstrap.servers" to Containers.kafka.bootstrapServers)).use { admin ->
            val partitionCounts =
                admin
                    .describeTopics(listOf(COMMANDS_TOPIC, RESULTS_TOPIC, DEAD_LETTER_TOPIC))
                    .allTopicNames()
                    .get()
                    .mapValues { (_, description) -> description.partitions().size }

            partitionCounts shouldBe mapOf(COMMANDS_TOPIC to 3, RESULTS_TOPIC to 3, DEAD_LETTER_TOPIC to 3)
        }
    }

    private fun reserve(orderId: Long, templateId: Long = template()): Reserved {
        val userCouponId = issued(templateId, 1)
        val response = reserveRequest(userCouponId, orderId)
        response.status shouldBe 200
        return Reserved(userCouponId = userCouponId, usageId = response.map["usageId"] as String)
    }

    private fun reserveRequest(userCouponId: Long, orderId: Long): HttpResult {
        return coupon.post(
            path = "/internal/v1/coupons/$userCouponId/reserve",
            body = mapOf(
                "orderId" to orderId,
                "paymentAttemptId" to "attempt-$orderId",
                "userId" to 1,
                "finalOrderAmount" to 20_000,
            ),
        )
    }

    private fun send(orderId: Long, body: String) {
        KafkaSupport.send(topic = COMMANDS_TOPIC, key = orderId.toString(), value = body)
    }

    private fun commandOf(fixture: String, orderId: Long, reserved: Reserved): String {
        return fixtureOf("coupon-usage-commands/v1/$fixture", orderId, reserved)
    }

    private fun confirmOf(orderId: Long, reserved: Reserved, discountAmount: Long): String {
        return commandOf("CONFIRM", orderId, reserved)
            .replace("\"discountAmount\":$FIXTURE_DISCOUNT_AMOUNT", "\"discountAmount\":$discountAmount")
    }

    private fun expectedResult(
        fixture: String,
        orderId: Long,
        reserved: Reserved,
        compensationCouponId: Long = FIXTURE_COMPENSATION_COUPON_ID,
    ): JsonNode {
        val text =
            fixtureOf("coupon-usage-results/v1/$fixture", orderId, reserved)
                .replace(
                    "\"compensationCouponId\":$FIXTURE_COMPENSATION_COUPON_ID",
                    "\"compensationCouponId\":$compensationCouponId",
                )
        return objectMapper.readTree(text)
    }

    private fun fixtureOf(path: String, orderId: Long, reserved: Reserved): String {
        return Contracts
            .fixture("$path.json")
            .replace("\"orderId\":$FIXTURE_ORDER_ID", "\"orderId\":$orderId")
            .replace(FIXTURE_USAGE_ID, reserved.usageId)
    }

    private fun usageUpdatedAt(usageId: String): Instant {
        return couponDatabase
            .sql("SELECT updated_at FROM coupon_usages WHERE usage_id = ?")
            .param(usageId)
            .query { resultSet, _ -> resultSet.getTimestamp(1).toInstant() }
            .single()
    }

    private fun commandLogCount(usageId: String, sequence: Int): Int {
        return couponDatabase
            .sql("SELECT COUNT(*) FROM coupon_usage_commands WHERE usage_id = ? AND sequence = ?")
            .params(usageId, sequence)
            .query(Int::class.java)
            .single()
    }

    private fun compensationCouponCount(usageId: String): Int {
        return couponDatabase
            .sql("SELECT COUNT(*) FROM user_coupons WHERE source_usage_id = ?")
            .param(usageId)
            .query(Int::class.java)
            .single()
    }

    private fun committedCommandOffset(partition: Int): Long? {
        return AdminClient
            .create(
                mapOf<String, Any>("bootstrap.servers" to Containers.kafka.bootstrapServers),
            ).use { admin ->
                admin
                    .listConsumerGroupOffsets(COMMANDS_GROUP)
                    .partitionsToOffsetAndMetadata()
                    .get()[TopicPartition(COMMANDS_TOPIC, partition)]
                    ?.offset()
            }
    }

    private fun compensationCouponId(usageId: String): Long {
        return couponDatabase
            .sql("SELECT id FROM user_coupons WHERE source_usage_id = ?")
            .param(usageId)
            .query(Long::class.java)
            .single()
    }

    companion object {
        private const val COMMANDS_TOPIC = "coupon-usage-commands"
        private const val COMMANDS_GROUP = "coupon-usage"
        private const val RECOVERY_TIMEOUT_MILLIS = 60_000L
        private const val RESULTS_TOPIC = "coupon-usage-results"
        private const val DEAD_LETTER_TOPIC = "coupon-usage-commands.DLT"
        private const val FIXTURE_ORDER_ID = 55L
        private const val FIXTURE_USAGE_ID = "c4b1e1b0-7c53-4a3a-8d0e-0f6f4a5b2c11_9"
        private const val FIXTURE_COMPENSATION_COUPON_ID = 42L
        private const val FIXTURE_DISCOUNT_AMOUNT = 3000L
        private const val FIXTURE_CANCEL_COMPLETED_AT = "2026-11-27T01:02:03.456Z"
        private val orderIds = AtomicLong(1_000)

        private fun nextOrderId(): Long {
            return orderIds.incrementAndGet()
        }

        @JvmStatic
        fun sharedScenarios(): List<Arguments> {
            val scenarios = jacksonObjectMapper().readTree(
                Contracts.fixture("coupon-usage-scenarios/v1/scenarios.json"),
            )
            return scenarios.values().map { scenario -> Arguments.of(scenario["name"].asString(), scenario["steps"]) }
        }

        @JvmStatic
        fun unreadableCommands(): List<Arguments> {
            return listOf(
                Arguments.argumentSet("깨진 JSON", "{깨진 JSON"),
                Arguments.argumentSet(
                    "알 수 없는 type",
                    """{"schemaVersion":1,"commandId":101,"type":"EXPIRE","orderId":55,"usageId":"a_1","data":{}}""",
                ),
                Arguments.argumentSet(
                    "data 없음",
                    """{"schemaVersion":1,"commandId":101,"type":"CONFIRM","orderId":55,"usageId":"a_1"}""",
                ),
                Arguments.argumentSet(
                    "type에 필요한 data 값 없음",
                    """{"schemaVersion":1,"commandId":101,"type":"RESTORE","orderId":55,"usageId":"a_1",""" +
                        """"data":{"fault":"SELLER"}}""",
                ),
                Arguments.argumentSet(
                    "필수 필드 없음",
                    """{"schemaVersion":1,"type":"CONFIRM","orderId":55,"usageId":"a_1","data":{"discountAmount":3000}}""",
                ),
                Arguments.argumentSet(
                    "지원하지 않는 schemaVersion",
                    """{"schemaVersion":2,"commandId":101,"type":"CONFIRM","orderId":55,"usageId":"a_1",""" +
                        """"data":{"discountAmount":3000}}""",
                ),
                Arguments.argumentSet(
                    "schemaVersion 없음",
                    """{"commandId":101,"type":"CONFIRM","orderId":55,"usageId":"a_1",""" +
                        """"data":{"discountAmount":3000}}""",
                ),
            )
        }
    }
}
