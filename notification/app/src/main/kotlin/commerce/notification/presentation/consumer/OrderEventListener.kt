package commerce.notification.presentation.consumer

import commerce.notification.application.ReceiveOrderEventService
import commerce.notification.presentation.consumer.dto.OrderEventMessage
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.support.Acknowledgment
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

/**
 * order-events 소비자. 메시지를 도메인 사건으로 바꿔 서비스에 넘기고, 커밋된 뒤에만 ack 합니다.
 * 깨진 메시지(JSON 오류·필드 없음)는 여기서 예외가 나고, 오류 처리기가 바로 DLT로 옮깁니다(config).
 */
@Component
class OrderEventListener(private val receive: ReceiveOrderEventService, private val json: ObjectMapper) {
    @KafkaListener(topics = ["order-events"], concurrency = "3")
    fun on(record: ConsumerRecord<String, String>, ack: Acknowledgment) {
        val message = json.readValue(record.value(), OrderEventMessage::class.java)
        receive(message.toOrderEvent())
        ack.acknowledge()
    }
}
