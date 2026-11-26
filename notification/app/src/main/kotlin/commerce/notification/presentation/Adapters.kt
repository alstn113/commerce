package commerce.notification.presentation

import com.fasterxml.jackson.databind.ObjectMapper
import commerce.notification.application.DispatchNotificationsService
import commerce.notification.application.PurgeNotificationsService
import commerce.notification.application.ListNotificationsService
import commerce.notification.application.ReceiveOrderEventService
import commerce.notification.domain.OrderEvent
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.support.Acknowledgment
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController
import java.time.Instant

/**
 * order-events 소비자. 메시지를 도메인 사건으로 바꿔 서비스에 넘기고, 커밋된 뒤에만 ack 합니다.
 * 깨진 메시지(JSON 오류·필드 없음)는 여기서 예외가 나고, 오류 처리기가 바로 DLT로 옮깁니다(config).
 */
@Component
class OrderEventListener(private val receive: ReceiveOrderEventService, private val json: ObjectMapper) {
    @KafkaListener(topics = ["order-events"], concurrency = "3")
    fun on(record: ConsumerRecord<String, String>, ack: Acknowledgment) {
        val n = json.readTree(record.value())
        @Suppress("UNCHECKED_CAST")
        val event = OrderEvent(
            eventId = n.required("eventId").asText(),
            type = n.required("type").asText(),
            orderId = n.required("orderId").asLong(),
            userId = n.required("userId").asLong(),
            occurredAt = Instant.parse(n.required("occurredAt").asText()),
            data = json.convertValue(n.path("data"), Map::class.java) as Map<String, Any?>? ?: emptyMap(),
        )
        receive(event)
        ack.acknowledge()
    }
}

@RestController
class NotificationController(private val list: ListNotificationsService) {
    @GetMapping("/users/{userId}/notifications")
    fun list(@PathVariable userId: Long) = list.invoke(userId)
}

@Component
@EnableScheduling
@ConditionalOnProperty("notification.jobs-enabled", havingValue = "true")
class NotificationJobs(private val dispatchNotifications: DispatchNotificationsService, private val purgeNotifications: PurgeNotificationsService) {
    @Scheduled(fixedDelay = 1000) fun dispatch() { while (dispatchNotifications() == 50) Unit }
    @Scheduled(fixedDelay = 3_600_000) fun purge() { while (purgeNotifications() > 0) Unit }
}
