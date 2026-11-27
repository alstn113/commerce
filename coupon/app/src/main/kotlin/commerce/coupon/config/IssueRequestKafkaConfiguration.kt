package commerce.coupon.config

import org.apache.kafka.clients.admin.NewTopic
import org.apache.kafka.common.TopicPartition
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.util.backoff.ExponentialBackOff
import tools.jackson.core.JacksonException
import java.time.format.DateTimeParseException

@Configuration
class IssueRequestKafkaConfiguration {
    /** 발급 요청 토픽: 파티션 3, 키 = 템플릿 */
    @Bean
    fun issueRequestsTopic(): NewTopic = TopicBuilder.name("coupon-issue-requests").partitions(3).replicas(1).build()

    @Bean
    fun issueRequestsDlt(): NewTopic = TopicBuilder.name("coupon-issue-requests.DLT").partitions(3).replicas(1).build()

    /**
     * 읽을 수 없는 요청은 바로 DLT(+경보), 그 밖(DB 일시 장애 등)은 간격을 늘리며 계속 재시도.
     * 접수(202)라고 답한 요청이라 버리지 않습니다: 재시도 동안 그 파티션은 멈추지만 유실은 없습니다.
     */
    @Bean
    fun errorHandler(kafka: KafkaTemplate<Any, Any>): DefaultErrorHandler {
        val toDlt = DeadLetterPublishingRecoverer(kafka) { r, _ -> TopicPartition("${r.topic()}.DLT", -1) }
        val log = LoggerFactory.getLogger("commerce.coupon.Dlt")
        return DefaultErrorHandler(
            { r, e -> log.error("ALERT issue request moved to DLT key={} offset={}: {}", r.key(), r.offset(), e.message); toDlt.accept(r, e) },
            ExponentialBackOff(500, 2.0).apply { maxInterval = 30_000 },
        ).apply {
            addNotRetryableExceptions(JacksonException::class.java, IllegalArgumentException::class.java, DateTimeParseException::class.java)
        }
    }
}
