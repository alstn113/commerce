package commerce.coupon

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.runApplication
import org.springframework.context.annotation.Bean
import java.time.Clock

@SpringBootApplication
class CouponApplication {
    @Bean
    @ConditionalOnMissingBean
    fun clock(): Clock = Clock.systemUTC()

    @Bean
    fun waitingRoomPolicy(
        @org.springframework.beans.factory.annotation.Value("\${coupon.first-come.admit-per-second:500}") admitPerSecond: Int,
        @org.springframework.beans.factory.annotation.Value("\${coupon.first-come.pass-seconds:60}") passSeconds: Long,
    ) = commerce.coupon.application.WaitingRoomPolicy(admitPerSecond, java.time.Duration.ofSeconds(passSeconds))

    /** 발급 요청 토픽: 파티션 3, 키 = 템플릿 */
    @Bean
    fun issueRequestsTopic(): org.apache.kafka.clients.admin.NewTopic =
        org.springframework.kafka.config.TopicBuilder.name("coupon-issue-requests").partitions(3).replicas(1).build()

    @Bean
    fun issueRequestsDlt(): org.apache.kafka.clients.admin.NewTopic =
        org.springframework.kafka.config.TopicBuilder.name("coupon-issue-requests.DLT").partitions(3).replicas(1).build()

    /**
     * 읽을 수 없는 요청은 바로 DLT(+경보), 그 밖(DB 일시 장애 등)은 간격을 늘리며 계속 재시도.
     * 접수(202)라고 답한 요청이라 버리지 않습니다: 재시도 동안 그 파티션은 멈추지만 유실은 없습니다.
     */
    @Bean
    fun errorHandler(kafka: org.springframework.kafka.core.KafkaTemplate<Any, Any>): org.springframework.kafka.listener.DefaultErrorHandler {
        val toDlt = org.springframework.kafka.listener.DeadLetterPublishingRecoverer(kafka) { r, _ -> org.apache.kafka.common.TopicPartition("${r.topic()}.DLT", -1) }
        val log = org.slf4j.LoggerFactory.getLogger("commerce.coupon.Dlt")
        return org.springframework.kafka.listener.DefaultErrorHandler(
            { r, e -> log.error("ALERT issue request moved to DLT key={} offset={}: {}", r.key(), r.offset(), e.message); toDlt.accept(r, e) },
            org.springframework.util.backoff.ExponentialBackOff(500, 2.0).apply { maxInterval = 30_000 },
        ).apply {
            addNotRetryableExceptions(com.fasterxml.jackson.core.JsonProcessingException::class.java, IllegalArgumentException::class.java, java.time.format.DateTimeParseException::class.java)
        }
    }
}

fun main(args: Array<String>) {
    // 설정 파일은 coupon.yml: 주문 서비스 테스트가 두 앱을 한 클래스패스에 올려도 application.yml이 섞이지 않게.
    runApplication<CouponApplication>(*args) { setDefaultProperties(mapOf("spring.config.name" to "coupon")) }
}
