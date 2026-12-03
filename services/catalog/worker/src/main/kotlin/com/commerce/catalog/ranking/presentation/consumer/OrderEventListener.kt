package com.commerce.catalog.ranking.presentation.consumer

import com.commerce.catalog.ranking.application.ApplyOrderEventService
import com.commerce.catalog.ranking.presentation.consumer.dto.OrderSaleMessage
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.support.Acknowledgment
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

@Component
class OrderEventListener(
    private val applyOrderEventService: ApplyOrderEventService,
    private val objectMapper: ObjectMapper,
) {
    @KafkaListener(
        topics = [ORDER_EVENTS_TOPIC],
        groupId = "\${catalog.ranking.consumer-group:catalog-ranking}",
        containerFactory = RANKING_CONTAINER_FACTORY,
        concurrency = "3",
        properties = ["auto.offset.reset=latest"],
    )
    fun on(record: ConsumerRecord<String, String>, acknowledgment: Acknowledgment) {
        val message = objectMapper.readValue(record.value(), OrderSaleMessage::class.java)
        message.toCommand()?.let { command -> applyOrderEventService(command) }
        acknowledgment.acknowledge()
    }

    companion object {
        const val ORDER_EVENTS_TOPIC = "order-events"
        const val RANKING_CONTAINER_FACTORY = "rankingKafkaListenerContainerFactory"
    }
}
