package com.daon.commerce.catalog.ranking.presentation.consumer

import com.daon.commerce.catalog.config.RankingKafkaConfig
import com.daon.commerce.catalog.config.WorkerOnly
import com.daon.commerce.catalog.ranking.application.ApplyOrderEventService
import com.daon.commerce.catalog.ranking.presentation.consumer.dto.OrderSaleMessage
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.support.Acknowledgment
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

@Component
@WorkerOnly
class OrderEventListener(
    private val applyOrderEventService: ApplyOrderEventService,
    private val objectMapper: ObjectMapper,
) {
    @KafkaListener(
        topics = [RankingKafkaConfig.ORDER_EVENTS_TOPIC],
        groupId = "\${catalog.ranking.consumer-group:catalog-ranking}",
        containerFactory = RankingKafkaConfig.RANKING_CONTAINER_FACTORY,
        concurrency = "3",
        properties = ["auto.offset.reset=latest"],
    )
    fun on(
        record: ConsumerRecord<String, String>,
        acknowledgment: Acknowledgment,
    ) {
        val message = objectMapper.readValue(record.value(), OrderSaleMessage::class.java)
        message.toCommand()?.let { command -> applyOrderEventService(command) }
        acknowledgment.acknowledge()
    }
}
