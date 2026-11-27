package com.daon.commerce.catalog.indexing.presentation.consumer

import com.daon.commerce.catalog.config.IndexingKafkaConfig
import com.daon.commerce.catalog.config.WorkerOnly
import com.daon.commerce.catalog.indexing.application.IndexProductEventsService
import com.daon.commerce.catalog.indexing.application.dto.IndexProductEventsCommand
import com.daon.commerce.catalog.indexing.application.exception.InvalidProductEventException
import com.daon.commerce.catalog.indexing.application.port.MessageSignerPort
import com.daon.commerce.catalog.indexing.domain.ProductEventOrigin
import com.daon.commerce.catalog.indexing.domain.ProductEventRecord
import com.daon.commerce.catalog.indexing.domain.ProductEventTopics
import com.daon.commerce.catalog.indexing.domain.RejectedProductEvent
import com.daon.commerce.catalog.indexing.presentation.consumer.dto.ProductEventMessage
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.springframework.kafka.annotation.KafkaListener
import org.springframework.kafka.support.Acknowledgment
import org.springframework.stereotype.Component
import tools.jackson.core.JacksonException
import tools.jackson.databind.ObjectMapper
import java.security.MessageDigest

@Component
@WorkerOnly
class ProductEventListener(
    private val indexProductEventsService: IndexProductEventsService,
    private val messageSignerPort: MessageSignerPort,
    private val objectMapper: ObjectMapper,
) {
    @KafkaListener(
        topics = [ProductEventTopics.PRODUCT_EVENTS],
        groupId = "\${catalog.indexing.consumer-group:catalog-indexer}",
        containerFactory = IndexingKafkaConfig.INDEXING_CONTAINER_FACTORY,
        concurrency = "3",
        autoStartup = "\${catalog.indexing.auto-startup:true}",
    )
    fun on(
        records: List<ConsumerRecord<String, String>>,
        acknowledgment: Acknowledgment,
    ) {
        val accepted = mutableListOf<ProductEventRecord>()
        val rejected = mutableListOf<RejectedProductEvent>()
        records.forEach { record ->
            val origin = originOf(record)
            try {
                verifySignature(record)
                val message = objectMapper.readValue(record.value(), ProductEventMessage::class.java)
                accepted += message.toRecord(origin)
            } catch (exception: InvalidProductEventException) {
                rejected += RejectedProductEvent(origin = origin, reason = exception.message.orEmpty())
            } catch (exception: JacksonException) {
                rejected += RejectedProductEvent(origin = origin, reason = UNREADABLE_BODY)
            }
        }
        indexProductEventsService(IndexProductEventsCommand(events = accepted, rejected = rejected))
        acknowledgment.acknowledge()
    }

    private fun verifySignature(record: ConsumerRecord<String, String>) {
        val key = record.key() ?: throw InvalidProductEventException("event has no key")
        val body = record.value() ?: throw InvalidProductEventException("event has no body")
        val presented = record.headers().lastHeader(ProductEventTopics.SIGNATURE_HEADER)?.value()
        val expected = messageSignerPort.sign(topic = record.topic(), key = key, value = body)
        if (presented == null || !MessageDigest.isEqual(expected.toByteArray(Charsets.UTF_8), presented)) {
            throw InvalidProductEventException("event signature is missing or wrong")
        }
    }

    private fun originOf(record: ConsumerRecord<String, String>): ProductEventOrigin {
        return ProductEventOrigin(
            topic = record.topic(),
            partition = record.partition(),
            offset = record.offset(),
            key = record.key(),
            value = record.value(),
            signature = record.headers().lastHeader(ProductEventTopics.SIGNATURE_HEADER)?.value()?.let { bytes ->
                String(bytes, Charsets.UTF_8)
            },
        )
    }

    companion object {
        const val UNREADABLE_BODY = "event body is unreadable"
    }
}
