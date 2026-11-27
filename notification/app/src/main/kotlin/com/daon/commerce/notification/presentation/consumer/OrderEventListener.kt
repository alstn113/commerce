package com.daon.commerce.notification.presentation.consumer

import com.daon.commerce.notification.application.ReceiveOrderEventService
import com.daon.commerce.notification.config.KafkaConsumerConfig
import com.daon.commerce.notification.presentation.consumer.dto.OrderEventMessage
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.support.Acknowledgment
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

@Component
class OrderEventListener(
    private val receiveOrderEventService: ReceiveOrderEventService,
    private val objectMapper: ObjectMapper,
) {
    @KafkaListener(topics = [KafkaConsumerConfig.ORDER_EVENTS_TOPIC], concurrency = "3")
    fun on(
        record: ConsumerRecord<String, String>,
        acknowledgment: Acknowledgment,
    ) {
        val message = objectMapper.readValue(record.value(), OrderEventMessage::class.java)
        receiveOrderEventService(message.toCommand())
        acknowledgment.acknowledge()
    }
}
