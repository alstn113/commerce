package com.commerce.catalog.indexing.presentation.consumer

import com.commerce.catalog.config.IndexingKafkaConfig
import com.commerce.catalog.config.WorkerOnly
import com.commerce.catalog.indexing.application.IndexProductEventsService
import com.commerce.catalog.indexing.application.dto.IndexProductEventsCommand
import com.commerce.catalog.indexing.application.exception.InvalidProductEventException
import com.commerce.catalog.indexing.domain.ProductEventOrigin
import com.commerce.catalog.indexing.domain.ProductEventRecord
import com.commerce.catalog.indexing.domain.ProductEventTopics
import com.commerce.catalog.indexing.domain.RejectedProductEvent
import com.commerce.catalog.indexing.presentation.consumer.dto.ProductEventMessage
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.support.Acknowledgment
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.ObjectMapper

@Component
@WorkerOnly
class ProductEventListener(
    private val indexProductEventsService: IndexProductEventsService,
    private val objectMapper: ObjectMapper,
) {
    @KafkaListener(
        topics = [ProductEventTopics.PRODUCT_EVENTS],
        groupId = "\${catalog.indexing.consumer-group:catalog-indexer}",
        containerFactory = IndexingKafkaConfig.INDEXING_CONTAINER_FACTORY,
        concurrency = "3",
        autoStartup = "\${catalog.indexing.auto-startup:true}",
    )
    fun on(records: List<ConsumerRecord<String, String>>, acknowledgment: Acknowledgment) {
        val accepted = mutableListOf<ProductEventRecord>()
        val rejected = mutableListOf<RejectedProductEvent>()
        records.forEach { record ->
            val origin = originOf(record)
            try {
                requireKeyAndBody(record)
                val message = objectMapper.readValue(record.value(), ProductEventMessage::class.java)
                accepted += message.toRecord(origin)
            } catch (exception: InvalidProductEventException) {
                rejected += RejectedProductEvent(origin = origin, reason = exception.message.orEmpty())
            } catch (ignored: JacksonException) {
                rejected += RejectedProductEvent(origin = origin, reason = UNREADABLE_BODY)
            }
        }
        indexProductEventsService(IndexProductEventsCommand(events = accepted, rejected = rejected))
        acknowledgment.acknowledge()
    }

    // 왜: 키나 본문이 없는 레코드는 재시도해도 안 읽히므로 무한 재시도에 묶이지 않게 DLT로 보냄
    private fun requireKeyAndBody(record: ConsumerRecord<String, String>) {
        if (record.key() == null) throw InvalidProductEventException("event has no key")
        if (record.value() == null) throw InvalidProductEventException("event has no body")
    }

    private fun originOf(record: ConsumerRecord<String, String>): ProductEventOrigin {
        return ProductEventOrigin(
            topic = record.topic(),
            partition = record.partition(),
            offset = record.offset(),
            key = record.key(),
            value = record.value(),
        )
    }

    companion object {
        const val UNREADABLE_BODY = "event body is unreadable"
    }
}
