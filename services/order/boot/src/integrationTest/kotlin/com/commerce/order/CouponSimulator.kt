package com.commerce.order

import com.commerce.support.Containers
import com.commerce.support.StubHttpServer
import com.commerce.support.TestClock
import com.commerce.support.eventually
import com.sun.net.httpserver.HttpExchange
import io.kotest.matchers.shouldBe
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerConfig
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.slf4j.LoggerFactory
import tools.jackson.databind.JsonNode
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit

// 왜: 규칙과 상태 전이의 정본은 coupon 모듈이라 여기는 order가 보는 REST 예약·Kafka 명령·결과의 입출력만 같은 모양으로 낸다
object CouponSimulator {
    class Reply(
        val outcome: String,
        val usageId: String? = null,
        val discountAmount: Long? = null,
        val compensationCouponId: Long? = null,
        val expiresAt: Instant? = null,
        val holderAttemptId: String? = null,
        val usageStatus: String? = null,
        val replayed: Boolean = false,
    ) {
        val kind: String
            get() {
                return KIND_OF_OUTCOME.getValue(outcome)
            }

        val httpStatus: Int
            get() {
                return HTTP_STATUS_OF_KIND.getValue(kind)
            }

        fun replay(): Reply {
            return Reply(
                outcome = outcome,
                usageId = usageId,
                discountAmount = discountAmount,
                compensationCouponId = compensationCouponId,
                expiresAt = expiresAt,
                replayed = true,
            )
        }
    }

    private class Template(
        val name: String,
        val type: String,
        val value: Long,
        val minOrderAmount: Long,
        val maxDiscount: Long?,
        val validDays: Int,
    ) {
        fun discountFor(amount: Long): Long {
            if (type == FIXED) {
                return minOf(amount, value)
            }
            return minOf(amount, amount * value / PERCENT, maxDiscount ?: Long.MAX_VALUE)
        }
    }

    private class UserCoupon(
        val userId: Long,
        val templateId: Long,
        val template: Template,
        var expiresAt: Instant,
        val source: String = ISSUED_SOURCE,
    ) {
        var status = "ISSUED"
        var holderAttemptId: String? = null
    }

    private class Usage(
        val attemptId: String,
        val userCouponId: Long,
        val discount: Long?,
        var status: String = "RESERVED",
    )

    private class LoggedReply(val hash: String, val reply: Reply)

    private const val FIXED = "FIXED"
    private const val PERCENT = 100
    private const val ISSUED_SOURCE = "ISSUE"
    private const val COMPENSATION_SOURCE = "COMPENSATION"
    private const val COMMANDS_TOPIC = "coupon-usage-commands"
    private const val RESULTS_TOPIC = "coupon-usage-results"
    private const val SCHEMA_VERSION = 1
    private const val RESERVE_PREFIX = "/internal/v1/coupons/"
    private const val DISCOUNTS_PATH = "/internal/v1/coupons/discounts"
    private const val RESERVE_SUFFIX = "/reserve"
    private const val SEQUENCE_RESERVE = 1
    private const val SEQUENCE_CONFIRM = 2
    private const val SEQUENCE_FINISH = 3
    private const val POLL_MILLIS = 100L
    private const val SEND_TIMEOUT_SECONDS = 3L
    private const val HTTP_OK = 200
    private const val HTTP_BAD_REQUEST = 400
    private const val HTTP_NOT_FOUND = 404
    private val compensationValidity: Duration = Duration.ofDays(7)
    private val openUsageStatuses = setOf("RESERVED", "CONFIRMED", "CONFIRM_REJECTED")

    private val KIND_OF_OUTCOME = mapOf(
        "RESERVED" to "DONE",
        "CONFIRMED" to "DONE",
        "RELEASED" to "DONE",
        "RESTORED" to "DONE",
        "NOT_RESTORED" to "DONE",
        "COMPENSATED" to "DONE",
        "CONFIRM_PENDING" to "RETRY",
        "BAD_USAGE_ID" to "BAD_REQUEST",
        "USAGE_NOT_FOUND" to "NOT_FOUND",
        "COUPON_NOT_FOUND" to "NOT_FOUND",
        "NO_RESERVATION" to "CONFLICT",
        "ALREADY_CONFIRMED" to "CONFLICT",
        "USAGE_CLOSED" to "CONFLICT",
        "COUPON_HELD" to "CONFLICT",
        "COUPON_EXPIRED" to "UNPROCESSABLE",
        "MIN_ORDER_AMOUNT_NOT_MET" to "UNPROCESSABLE",
        "AMOUNT_MISMATCH" to "UNPROCESSABLE",
        "IDEMPOTENCY_MISMATCH" to "UNPROCESSABLE",
    )
    private val HTTP_STATUS_OF_KIND = mapOf(
        "DONE" to 200,
        "RETRY" to 425,
        "BAD_REQUEST" to 400,
        "NOT_FOUND" to 404,
        "CONFLICT" to 409,
        "UNPROCESSABLE" to 422,
    )

    private val log = LoggerFactory.getLogger(CouponSimulator::class.java)
    private val objectMapper = jacksonObjectMapper()
    private val lock = Any()
    private val templates = mutableMapOf<Long, Template>()
    private val coupons = mutableMapOf<Long, UserCoupon>()
    private val usages = mutableMapOf<String, Usage>()
    private val loggedReplies = mutableMapOf<String, LoggedReply>()
    private var nextTemplateId = 1L
    private var nextCouponId = 1L
    private var refusedReserveOutcome: String? = null
    private var lostResults = 0
    private var consumerStarted = false

    @Volatile private var consumerAssigned = false

    @Volatile private var pauseRequested = false

    @Volatile private var pauseAcknowledged = false

    private val server: StubHttpServer by lazy {
        StubHttpServer("coupon-simulator").also { stub ->
            stub.route(RESERVE_PREFIX) { exchange -> serveReserve(stub, exchange) }
            stub.route(DISCOUNTS_PATH) { exchange -> serveDiscounts(stub, exchange) }
            stub.start()
        }
    }

    val url: String
        get() {
            return server.url
        }

    fun template(
        name: String = "쿠폰",
        type: String = FIXED,
        value: Long = 3_000,
        minOrderAmount: Long = 10_000,
        maxDiscount: Long? = null,
        validDays: Int = 30,
    ): Long {
        synchronized(lock) {
            val templateId = nextTemplateId++
            templates[templateId] = Template(
                name = name,
                type = type,
                value = value,
                minOrderAmount = minOrderAmount,
                maxDiscount = maxDiscount,
                validDays = validDays,
            )
            return templateId
        }
    }

    fun issue(templateId: Long, userId: Long): Long {
        synchronized(lock) {
            val template = templates.getValue(templateId)
            val userCouponId = nextCouponId++
            coupons[userCouponId] = UserCoupon(
                userId = userId,
                templateId = templateId,
                template = template,
                expiresAt = TestClock.instant().plus(Duration.ofDays(template.validDays.toLong())),
            )
            return userCouponId
        }
    }

    fun couponStatus(userCouponId: Long): String {
        synchronized(lock) {
            val coupon = coupons.getValue(userCouponId)
            if (coupon.status == "ISSUED" && !coupon.expiresAt.isAfter(TestClock.instant())) {
                return "EXPIRED"
            }
            return coupon.status
        }
    }

    fun usageStatus(usageId: String): String? {
        synchronized(lock) {
            return usages[usageId]?.status
        }
    }

    fun compensationCouponIds(): List<Long> {
        synchronized(lock) {
            return coupons.filterValues { coupon -> coupon.source == COMPENSATION_SOURCE }.keys.toList()
        }
    }

    fun expire(userCouponId: Long) {
        synchronized(lock) {
            coupons.getValue(userCouponId).expiresAt = TestClock.instant()
        }
    }

    fun refuseReserves(outcome: String?) {
        synchronized(lock) {
            refusedReserveOutcome = outcome
        }
    }

    fun loseResults(count: Int) {
        synchronized(lock) {
            lostResults = count
        }
    }

    fun <T> whileStopped(block: () -> T): T {
        pauseRequested = true
        eventually { pauseAcknowledged shouldBe true }
        try {
            return block()
        } finally {
            pauseRequested = false
            eventually { pauseAcknowledged shouldBe false }
        }
    }

    fun reset() {
        synchronized(lock) {
            templates.clear()
            coupons.clear()
            usages.clear()
            loggedReplies.clear()
            nextTemplateId = 1
            nextCouponId = 1
            refusedReserveOutcome = null
            lostResults = 0
        }
    }

    fun start() {
        synchronized(lock) {
            if (consumerStarted) {
                return
            }
            consumerStarted = true
        }
        Thread({ consumeCommands() }, "coupon-simulator-consumer").apply { isDaemon = true }.start()
        eventually { consumerAssigned shouldBe true }
    }

    fun reserve(userCouponId: Long, request: JsonNode): Reply {
        val orderId = request.get("orderId").asLong()
        val attemptId = request.get("paymentAttemptId").asString()
        val userId = request.get("userId").asLong()
        val amount = request.get("finalOrderAmount").asLong()
        val usageId = "${attemptId}_$userCouponId"
        val hash = "reserve|$userCouponId|$orderId|$attemptId|$userId|$amount"
        synchronized(lock) {
            usages[usageId]?.let { usage -> return replayReserve(usageId, usage, hash) }
            val coupon = coupons[userCouponId]
            val refused = refusedReserveOutcome
            return when {
                refused != null -> Reply(refused)

                coupon == null || coupon.userId != userId -> Reply("COUPON_NOT_FOUND")

                amount < coupon.template.minOrderAmount -> Reply("MIN_ORDER_AMOUNT_NOT_MET")

                coupon.status == "ISSUED" && coupon.expiresAt.isAfter(TestClock.instant()) ->
                    reserveIssued(usageId, userCouponId, coupon, attemptId, amount, hash)

                coupon.status == "ISSUED" -> Reply("COUPON_EXPIRED")

                else -> Reply("COUPON_HELD", holderAttemptId = coupon.holderAttemptId)
            }
        }
    }

    fun calculate(userId: Long, orderAmount: Long): String {
        synchronized(lock) {
            val now = TestClock.instant()
            val calculated = coupons
                .filter { (_, coupon) ->
                    coupon.userId == userId &&
                        coupon.status == "ISSUED" &&
                        coupon.expiresAt.isAfter(now) &&
                        orderAmount >= coupon.template.minOrderAmount
                }.map { (userCouponId, coupon) -> userCouponId to coupon }
                .sortedByDescending { (_, coupon) -> coupon.template.discountFor(orderAmount) }
                .map { (userCouponId, coupon) ->
                    linkedMapOf<String, Any?>(
                        "userCouponId" to userCouponId,
                        "templateId" to coupon.templateId,
                        "name" to coupon.template.name,
                        "discountType" to coupon.template.type,
                        "discountValue" to coupon.template.value,
                        "maxDiscount" to coupon.template.maxDiscount,
                        "minOrderAmount" to coupon.template.minOrderAmount,
                        "expiresAt" to coupon.expiresAt.toString(),
                        "discountAmount" to coupon.template.discountFor(orderAmount),
                    )
                }
            return objectMapper.writeValueAsString(mapOf("coupons" to calculated))
        }
    }

    fun handle(command: JsonNode): Reply {
        val usageId = command.get("usageId").asString()
        val data = command.get("data")
        synchronized(lock) {
            return when (command.get("type").asString()) {
                "CONFIRM" -> confirm(usageId, data.get("discountAmount").asLong())

                "RELEASE" -> release(usageId, data.get("reason").asString())

                else -> restore(
                    usageId = usageId,
                    cancelCompletedAt = Instant.parse(data.get("cancelCompletedAt").asString()),
                    fault = data.get("fault").asString(),
                )
            }
        }
    }

    fun resultOf(command: JsonNode, reply: Reply): String {
        val message = linkedMapOf<String, Any?>(
            "schemaVersion" to SCHEMA_VERSION,
            "commandId" to command.get("commandId").asLong(),
            "orderId" to command.get("orderId").asLong(),
            "usageId" to command.get("usageId").asString(),
            "type" to command.get("type").asString(),
            "kind" to reply.kind,
            "outcome" to reply.outcome,
            "compensationCouponId" to reply.compensationCouponId,
            "expiresAt" to reply.expiresAt?.toString(),
        )
        return objectMapper.writeValueAsString(message.filterValues { value -> value != null })
    }

    fun restBodyOf(reply: Reply): String {
        val body = if (reply.kind == "DONE") {
            linkedMapOf<String, Any?>(
                "usageId" to reply.usageId,
                "discountAmount" to reply.discountAmount,
                "replayed" to if (reply.replayed) true else null,
            )
        } else {
            linkedMapOf<String, Any?>(
                "code" to reply.outcome,
                "usageStatus" to reply.usageStatus,
                "holderAttemptId" to reply.holderAttemptId,
            )
        }
        return objectMapper.writeValueAsString(body.filterValues { value -> value != null })
    }

    private fun reserveIssued(
        usageId: String,
        userCouponId: Long,
        coupon: UserCoupon,
        attemptId: String,
        amount: Long,
        hash: String,
    ): Reply {
        val discount = coupon.template.discountFor(amount)
        coupon.status = "RESERVED"
        coupon.holderAttemptId = attemptId
        usages[usageId] = Usage(attemptId = attemptId, userCouponId = userCouponId, discount = discount)
        return record(usageId, SEQUENCE_RESERVE, hash, Reply("RESERVED", usageId, discount))
    }

    private fun replayReserve(usageId: String, usage: Usage, hash: String): Reply {
        if (usage.status !in openUsageStatuses) {
            return Reply("USAGE_CLOSED", usageStatus = usage.status)
        }
        return replay(usageId, SEQUENCE_RESERVE, hash) ?: Reply("USAGE_CLOSED", usageStatus = usage.status)
    }

    private fun confirm(usageId: String, discountAmount: Long): Reply {
        val usage = usages[usageId] ?: return Reply("USAGE_NOT_FOUND")
        val hash = "confirm|$usageId|$discountAmount"
        replay(usageId, SEQUENCE_CONFIRM, hash)?.let { replayed -> return replayed }
        if (usage.status != "RESERVED") {
            return Reply("NO_RESERVATION", usageStatus = usage.status)
        }
        if (discountAmount != usage.discount) {
            usage.status = "CONFIRM_REJECTED"
            return record(usageId, SEQUENCE_CONFIRM, hash, Reply("AMOUNT_MISMATCH"))
        }
        coupons.getValue(usage.userCouponId).status = "USED"
        usage.status = "CONFIRMED"
        return record(usageId, SEQUENCE_CONFIRM, hash, Reply("CONFIRMED"))
    }

    private fun release(usageId: String, reason: String): Reply {
        val hash = "release|$usageId|$reason"
        val usage = usages[usageId] ?: return leaveTombstone(usageId, hash)
        replay(usageId, SEQUENCE_FINISH, hash)?.let { replayed -> return replayed }
        return when (usage.status) {
            "RESERVED", "CONFIRM_REJECTED" -> releaseReserved(usageId, usage, hash)
            "CONFIRMED" -> Reply("ALREADY_CONFIRMED")
            else -> Reply("USAGE_CLOSED", usageStatus = usage.status)
        }
    }

    // 왜: 해제가 예약보다 먼저 도착하면 그 시도의 늦은 예약을 막으려고 닫힌 사용 건을 먼저 남긴다
    private fun leaveTombstone(usageId: String, hash: String): Reply {
        val separator = usageId.lastIndexOf('_')
        val userCouponId = usageId.substring(separator + 1).toLongOrNull()
        if (separator <= 0 || userCouponId == null) {
            return Reply("BAD_USAGE_ID")
        }
        usages[usageId] = Usage(
            attemptId = usageId.substring(0, separator),
            userCouponId = userCouponId,
            discount = null,
            status = "RELEASED",
        )
        return record(usageId, SEQUENCE_FINISH, hash, Reply("RELEASED"))
    }

    private fun releaseReserved(usageId: String, usage: Usage, hash: String): Reply {
        val coupon = coupons.getValue(usage.userCouponId)
        if (coupon.status == "RESERVED" && coupon.holderAttemptId == usage.attemptId) {
            coupon.status = "ISSUED"
            coupon.holderAttemptId = null
        }
        usage.status = "RELEASED"
        return record(usageId, SEQUENCE_FINISH, hash, Reply("RELEASED"))
    }

    private fun restore(usageId: String, cancelCompletedAt: Instant, fault: String): Reply {
        val usage = usages[usageId] ?: return Reply("USAGE_NOT_FOUND")
        val hash = "restore|$usageId|$cancelCompletedAt|$fault"
        replay(usageId, SEQUENCE_FINISH, hash)?.let { replayed -> return replayed }
        return when (usage.status) {
            "RESERVED" -> Reply("CONFIRM_PENDING")
            "CONFIRM_REJECTED" -> releaseReserved(usageId, usage, hash)
            "CONFIRMED" -> restoreConfirmed(usageId, usage, cancelCompletedAt, fault, hash)
            else -> Reply("USAGE_CLOSED", usageStatus = usage.status)
        }
    }

    private fun restoreConfirmed(
        usageId: String,
        usage: Usage,
        cancelCompletedAt: Instant,
        fault: String,
        hash: String,
    ): Reply {
        val coupon = coupons.getValue(usage.userCouponId)
        if (coupon.expiresAt.isAfter(cancelCompletedAt)) {
            coupon.status = "ISSUED"
            coupon.holderAttemptId = null
            usage.status = "RESTORED"
            return record(usageId, SEQUENCE_FINISH, hash, Reply("RESTORED"))
        }
        if (fault == "CUSTOMER") {
            usage.status = "NOT_RESTORED"
            return record(usageId, SEQUENCE_FINISH, hash, Reply("NOT_RESTORED"))
        }
        val expiresAt = TestClock.instant().plus(compensationValidity)
        val compensationCouponId = nextCouponId++
        coupons[compensationCouponId] = UserCoupon(
            userId = coupon.userId,
            templateId = coupon.templateId,
            template = coupon.template,
            expiresAt = expiresAt,
            source = COMPENSATION_SOURCE,
        )
        usage.status = "COMPENSATED"
        val reply = Reply("COMPENSATED", compensationCouponId = compensationCouponId, expiresAt = expiresAt)
        return record(usageId, SEQUENCE_FINISH, hash, reply)
    }

    private fun replay(usageId: String, sequence: Int, hash: String): Reply? {
        val logged = loggedReplies["$usageId/$sequence"] ?: return null
        if (logged.hash != hash) {
            return Reply("IDEMPOTENCY_MISMATCH")
        }
        return logged.reply.replay()
    }

    private fun record(
        usageId: String,
        sequence: Int,
        hash: String,
        reply: Reply,
    ): Reply {
        loggedReplies["$usageId/$sequence"] = LoggedReply(hash, reply)
        return reply
    }

    private fun serveReserve(stub: StubHttpServer, exchange: HttpExchange) {
        val userCouponId = exchange.requestURI.path
            .removePrefix(RESERVE_PREFIX)
            .removeSuffix(RESERVE_SUFFIX)
            .toLongOrNull()
        if (userCouponId == null || exchange.requestMethod != "POST") {
            stub.send(exchange, HTTP_NOT_FOUND, """{"code":"NOT_FOUND"}""")
            return
        }
        val reply = reserve(userCouponId, objectMapper.readTree(exchange.requestBody.readAllBytes()))
        stub.send(exchange, reply.httpStatus, restBodyOf(reply))
    }

    private fun serveDiscounts(stub: StubHttpServer, exchange: HttpExchange) {
        val query = stub.queryOf(exchange)
        val userId = query["userId"]?.toLongOrNull()
        val orderAmount = query["orderAmount"]?.toLongOrNull()
        if (exchange.requestMethod != "GET" || userId == null || orderAmount == null) {
            stub.send(exchange, HTTP_BAD_REQUEST, """{"code":"BAD_REQUEST"}""")
            return
        }
        stub.send(exchange, HTTP_OK, calculate(userId = userId, orderAmount = orderAmount))
    }

    private fun consumeCommands() {
        KafkaConsumer<String, String>(consumerConfig()).use { consumer ->
            KafkaProducer<String, String>(producerConfig()).use { producer ->
                val partitions = consumer
                    .partitionsFor(COMMANDS_TOPIC)
                    .map { info -> TopicPartition(COMMANDS_TOPIC, info.partition()) }
                consumer.assign(partitions)
                consumer.seekToEnd(partitions)
                partitions.forEach { partition -> consumer.position(partition) }
                consumerAssigned = true
                while (true) {
                    applyPause(consumer, partitions)
                    consumer.poll(Duration.ofMillis(POLL_MILLIS)).forEach { record -> answer(record, producer) }
                }
            }
        }
    }

    private fun applyPause(consumer: KafkaConsumer<String, String>, partitions: List<TopicPartition>) {
        if (pauseRequested && !pauseAcknowledged) {
            consumer.pause(partitions)
            pauseAcknowledged = true
        }
        if (!pauseRequested && pauseAcknowledged) {
            consumer.resume(partitions)
            pauseAcknowledged = false
        }
    }

    private fun answer(record: ConsumerRecord<String, String>, producer: KafkaProducer<String, String>) {
        try {
            val command = objectMapper.readTree(record.value())
            val reply = handle(command)
            if (consumeLostResult()) {
                return
            }
            val body = resultOf(command, reply)
            producer.send(ProducerRecord(RESULTS_TOPIC, record.key(), body)).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (exception: Exception) {
            log.error("쿠폰 시뮬레이터가 명령을 처리하지 못함 key={}", record.key(), exception)
        }
    }

    private fun consumeLostResult(): Boolean {
        synchronized(lock) {
            if (lostResults == 0) {
                return false
            }
            lostResults--
            return true
        }
    }

    private fun consumerConfig(): Map<String, Any> {
        return mapOf(
            ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to Containers.kafka.bootstrapServers,
            ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG to false,
            ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java,
            ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java,
        )
    }

    private fun producerConfig(): Map<String, Any> {
        return mapOf(
            ProducerConfig.BOOTSTRAP_SERVERS_CONFIG to Containers.kafka.bootstrapServers,
            ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG to StringSerializer::class.java,
            ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG to StringSerializer::class.java,
        )
    }
}
