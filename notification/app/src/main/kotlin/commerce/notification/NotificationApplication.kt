package commerce.notification

import commerce.notification.application.MessageSenderPort
import commerce.notification.infra.sender.FakeMessageSender
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.DefaultErrorHandler
import java.time.Clock

@SpringBootApplication
class NotificationApplication {
    @Bean @ConditionalOnMissingBean
    fun clock(): Clock = Clock.systemUTC()

    @Bean @ConditionalOnMissingBean
    fun messageSender(): MessageSenderPort = FakeMessageSender()

    @Bean
    fun dispatchPolicy(@org.springframework.beans.factory.annotation.Value("\${notification.max-attempts}") maxAttempts: Int) =
        commerce.notification.application.DispatchPolicy(maxAttempts)

    /**
     * 실패를 두 종류로 나눕니다.
     * - 읽을 수 없는 메시지(깨진 JSON, 필드 없음): 다시 해도 같으니 바로 order-events.DLT로 옮기고 다음 메시지로 갑니다.
     * - 그 밖(DB 재시작·풀 고갈·데드락 등 일시 장애): 정상 사건이니 DLT로 버리지 않고 간격을 늘리며 계속 재시도합니다.
     *   그동안 그 파티션은 멈추지만 유실은 없습니다(DB가 살아나면 이어서 처리).
     */
    @Bean
    fun errorHandler(kafka: KafkaTemplate<Any, Any>): DefaultErrorHandler {
        // 이름을 명시(버전마다 기본 접미사가 다름), 파티션 -1 = DLT 파티션 수와 상관없이 Kafka가 고름
        val toDlt = DeadLetterPublishingRecoverer(kafka) { r, _ -> org.apache.kafka.common.TopicPartition("${r.topic()}.DLT", -1) }
        // DLT로 간 사건은 그 주문의 알림 하나가 빠진다는 뜻이라 사람이 봐야 합니다.
        val log = org.slf4j.LoggerFactory.getLogger("commerce.notification.Dlt")
        return DefaultErrorHandler(
        { r, e -> log.error("ALERT event moved to DLT topic={} partition={} offset={} key={}: {}", r.topic(), r.partition(), r.offset(), r.key(), e.message); toDlt.accept(r, e) },
        org.springframework.util.backoff.ExponentialBackOff(500, 2.0).apply { maxInterval = 30_000 }, // 최대 시도 횟수 없음
        ).apply {
            addNotRetryableExceptions(
                com.fasterxml.jackson.core.JsonProcessingException::class.java,
                IllegalArgumentException::class.java,
                java.time.format.DateTimeParseException::class.java,
            )
        }
    }

    /** DLT를 직접 만들어 둡니다. 브로커 자동 생성이 꺼져 있으면 DLT 발행이 실패해 파티션이 영원히 막히기 때문입니다. */
    @Bean
    fun deadLetterTopic(): org.apache.kafka.clients.admin.NewTopic =
        org.springframework.kafka.config.TopicBuilder.name("order-events.DLT").partitions(3).replicas(1).build()
}

fun main(args: Array<String>) {
    runApplication<NotificationApplication>(*args) { setDefaultProperties(mapOf("spring.config.name" to "notification")) }
}
