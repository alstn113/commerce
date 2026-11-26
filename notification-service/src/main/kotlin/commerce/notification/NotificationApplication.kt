package commerce.notification

import com.fasterxml.jackson.databind.ObjectMapper
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.kafka.support.Acknowledgment
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger

@SpringBootApplication
class NotificationApplication {
    @Bean @ConditionalOnMissingBean
    fun clock(): Clock = Clock.systemUTC()

    @Bean @ConditionalOnMissingBean
    fun messageSender(): MessageSender = FakeMessageSender()

    /**
     * 실패를 두 종류로 나눕니다.
     * - 읽을 수 없는 메시지(깨진 JSON, 필드 없음): 다시 해도 같으니 바로 order-events.DLT로 옮기고 다음 메시지로 갑니다.
     * - 그 밖(DB 재시작·풀 고갈·데드락 등 일시 장애): 정상 사건이니 DLT로 버리지 않고 간격을 늘리며 계속 재시도합니다.
     *   그동안 그 파티션은 멈추지만 유실은 없습니다(DB가 살아나면 이어서 처리).
     */
    @Bean
    fun errorHandler(kafka: KafkaTemplate<Any, Any>) = DefaultErrorHandler(
        // 이름을 명시(버전마다 기본 접미사가 다름), 파티션 -1 = DLT 파티션 수와 상관없이 Kafka가 고름
        DeadLetterPublishingRecoverer(kafka) { r, _ -> org.apache.kafka.common.TopicPartition("${r.topic()}.DLT", -1) },
        org.springframework.util.backoff.ExponentialBackOff(500, 2.0).apply { maxInterval = 30_000 }, // 최대 시도 횟수 없음
    ).apply {
        addNotRetryableExceptions(
            com.fasterxml.jackson.core.JsonProcessingException::class.java,
            IllegalArgumentException::class.java,
            java.time.format.DateTimeParseException::class.java,
        )
    }

    /** DLT를 직접 만들어 둡니다. 브로커 자동 생성이 꺼져 있으면 DLT 발행이 실패해 파티션이 영원히 막히기 때문입니다. */
    @Bean
    fun deadLetterTopic(): org.apache.kafka.clients.admin.NewTopic =
        org.springframework.kafka.config.TopicBuilder.name("order-events.DLT").partitions(3).replicas(1).build()
}

fun main(args: Array<String>) {
    runApplication<NotificationApplication>(*args) { setDefaultProperties(mapOf("spring.config.name" to "notification")) }
}

fun Instant.ts(): java.sql.Timestamp = java.sql.Timestamp.from(this)

/** 문자·푸시 업체 포트. idempotencyKey = 알림 ID라, 업체가 지원하면 재전송이 두 번 발송되지 않습니다. */
interface MessageSender {
    fun send(userId: Long, message: String, idempotencyKey: String)
}

/** 가짜 업체: 다음 N번 실패, 지연을 주입할 수 있습니다. */
class FakeMessageSender : MessageSender {
    data class Sent(val userId: Long, val message: String, val key: String)

    val sent = ConcurrentLinkedQueue<Sent>()
    val failNext = AtomicInteger()
    @Volatile var down = false

    fun reset() { sent.clear(); failNext.set(0); down = false }

    override fun send(userId: Long, message: String, idempotencyKey: String) {
        if (down || failNext.getAndUpdate { maxOf(0, it - 1) } > 0) throw IllegalStateException("vendor unavailable")
        if (sent.none { it.key == idempotencyKey }) sent.add(Sent(userId, message, idempotencyKey))
    }
}

/**
 * order-events 소비자. 한 트랜잭션에서 inbox(중복 제거) + 보낼 알림을 쓰고, 커밋된 뒤에만 오프셋을 넘깁니다.
 * - 커밋 뒤 ack 전에 죽으면 같은 메시지가 다시 오고 inbox가 버립니다.
 * - 업체 호출은 여기서 하지 않습니다. 업체가 느려도 소비는 밀리지 않습니다.
 */
@Component
class OrderEventConsumer(
    private val db: JdbcClient,
    private val clock: Clock,
    private val json: ObjectMapper,
    private val tx: TransactionTemplate,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    @KafkaListener(topics = ["order-events"], concurrency = "3")
    fun on(record: ConsumerRecord<String, String>, ack: Acknowledgment) {
        val e = json.readTree(record.value()) // 깨진 JSON이면 예외 → 재시도 2번 → DLT
        val eventId = e.required("eventId").asText()
        val type = e.required("type").asText()
        val orderId = e.required("orderId").asLong()
        val userId = e.required("userId").asLong()
        val data = e.path("data")
        val now = clock.instant()
        try {
            tx.executeWithoutResult {
                db.sql("INSERT INTO inbox(event_id, order_id, type, occurred_at, received_at) VALUES (?, ?, ?, ?, ?)")
                    .params(eventId, orderId, type, Instant.parse(e.required("occurredAt").asText()).ts(), now.ts()).update()
                val message = messageOf(type, orderId, data)
                if (message != null) {
                    db.sql(
                        """INSERT INTO notifications(event_id, user_id, order_id, type, message, status, next_attempt_at)
                           VALUES (?, ?, ?, ?, ?, 'PENDING', ?)""",
                    ).params(eventId, userId, orderId, type, message, now.ts()).update()
                }
            }
        } catch (dup: DuplicateKeyException) {
            log.info("duplicate event {} ignored", eventId)
        }
        ack.acknowledge()
    }

    private fun messageOf(type: String, orderId: Long, d: com.fasterxml.jackson.databind.JsonNode): String? = when (type) {
        "ORDER_PAID" -> "주문 #$orderId 결제가 완료됐어요. 결제 금액 ${d.path("paidAmount").asLong()}원"
        "PAYMENT_FAILED" -> "주문 #$orderId 결제가 실패했어요. 다른 결제 수단으로 다시 시도해 주세요"
        "ORDER_PARTIALLY_CANCELED" -> "주문 #$orderId 일부가 취소됐어요. 환불 ${d.path("refundAmount").asLong()}원"
        "ORDER_CANCELED" -> "주문 #$orderId 이 취소됐어요. 환불 ${d.path("refundAmount").asLong()}원"
        "ORDER_EXPIRED" -> "주문 #$orderId 결제 기한이 지나 주문이 취소됐어요"
        "COUPON_COMPENSATED" -> "주문 #$orderId 취소로 보상 쿠폰을 드렸어요. ${d.path("expiresAt").asText()}까지 쓸 수 있어요"
        else -> null // 모르는 사건은 inbox에만 남기고 알림은 안 보냄(새 사건 종류가 생겨도 소비가 멈추지 않게)
    }
}

/**
 * 발송 작업. 집기(임대) → 업체 호출(커넥션 없이) → 기록. 실패하면 백오프 재시도, maxAttempts를 넘으면 DEAD.
 * DEAD는 사람이 보는 실패함(알림 단위 DLQ)입니다. Kafka DLT는 "읽을 수 없는 메시지", DEAD는 "보낼 수 없는 알림"입니다.
 */
@Component
class Dispatcher(
    private val db: JdbcClient,
    private val clock: Clock,
    private val sender: MessageSender,
    private val tx: TransactionTemplate,
    @org.springframework.beans.factory.annotation.Value("\${notification.max-attempts}") private val maxAttempts: Int,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    private data class Row(val id: Long, val userId: Long, val message: String, val attempts: Int, val token: String)

    fun dispatchOnce(limit: Int = 50): Int {
        val rows = tx.execute {
            val now = clock.instant()
            val token = UUID.randomUUID().toString()
            fun pick(cond: String, n: Int) = db.sql("SELECT id, user_id, message, attempts FROM notifications WHERE $cond ORDER BY id LIMIT ? FOR UPDATE SKIP LOCKED")
                .params(now.ts(), n).query { rs, _ -> Row(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getInt(4), token) }.list()
            val expired = pick("status = 'SENDING' AND lease_until <= ?", limit)
            val rows = expired + pick("status = 'PENDING' AND next_attempt_at <= ?", limit - expired.size)
            if (rows.isNotEmpty()) {
                db.sql("UPDATE notifications SET status = 'SENDING', lease_token = :t, lease_until = :u WHERE id IN (:ids)")
                    .param("t", token).param("u", now.plus(Duration.ofSeconds(30)).ts()).param("ids", rows.map { it.id }).update()
            }
            rows
        }!!
        rows.forEach { r ->
            val error = try { sender.send(r.userId, r.message, "notification-${r.id}"); null } catch (e: Exception) { e.message ?: "error" }
            val now = clock.instant()
            if (error == null) {
                db.sql("UPDATE notifications SET status = 'SENT', attempts = attempts + 1, sent_at = ?, lease_token = NULL WHERE id = ? AND lease_token = ?")
                    .params(now.ts(), r.id, r.token).update()
            } else {
                val dead = r.attempts + 1 >= maxAttempts
                if (dead) log.error("ALERT notification {} dead after {} attempts: {}", r.id, r.attempts + 1, error)
                db.sql(
                    """UPDATE notifications SET status = ?, attempts = attempts + 1, next_attempt_at = ?, last_error = ?, lease_token = NULL
                       WHERE id = ? AND lease_token = ?""",
                ).params(if (dead) "DEAD" else "PENDING", now.plus(Duration.ofSeconds(1L shl minOf(r.attempts, 6))).ts(), error.take(200), r.id, r.token).update()
            }
        }
        return rows.size
    }
}

@RestController
class NotificationController(private val db: JdbcClient) {
    @GetMapping("/users/{userId}/notifications")
    fun list(@PathVariable userId: Long) =
        db.sql("SELECT id, order_id, type, message, status FROM notifications WHERE user_id = ? ORDER BY id").param(userId)
            .query { rs, _ -> mapOf("id" to rs.getLong(1), "orderId" to rs.getLong(2), "type" to rs.getString(3), "message" to rs.getString(4), "status" to rs.getString(5)) }
            .list()
}

@Component
@EnableScheduling
@ConditionalOnProperty("notification.jobs-enabled", havingValue = "true")
class NotificationJobs(private val dispatcher: Dispatcher) {
    @Scheduled(fixedDelay = 1000) fun dispatch() { while (dispatcher.dispatchOnce() == 50) Unit }
}
