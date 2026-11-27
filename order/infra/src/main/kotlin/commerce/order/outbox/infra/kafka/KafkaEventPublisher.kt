package commerce.order.outbox.infra.kafka

import commerce.order.outbox.application.port.EventPublishPort
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component

const val ORDER_EVENTS_TOPIC = "order-events"

@Component
class KafkaEventPublisher(private val kafka: KafkaTemplate<String, String>) : EventPublishPort {
    override fun publish(key: String, value: String) = kafka.send(ORDER_EVENTS_TOPIC, key, value)
}
