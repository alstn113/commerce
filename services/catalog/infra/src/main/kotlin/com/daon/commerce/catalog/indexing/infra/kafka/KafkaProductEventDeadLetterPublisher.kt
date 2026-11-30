package com.daon.commerce.catalog.indexing.infra.kafka

import com.daon.commerce.catalog.indexing.application.ProductEventDeadLetterPublisher
import com.daon.commerce.catalog.indexing.application.exception.IndexUnavailableException
import com.daon.commerce.catalog.indexing.domain.ProductEventTopics
import com.daon.commerce.catalog.indexing.domain.RejectedProductEvent
import org.apache.kafka.clients.producer.ProducerRecord
import org.slf4j.LoggerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.stereotype.Component
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

@Component
class KafkaProductEventDeadLetterPublisher(private val kafkaTemplate: KafkaTemplate<String, String>) :
    ProductEventDeadLetterPublisher {
    private val deadLetterLog = LoggerFactory.getLogger("com.daon.commerce.catalog.indexing.DeadLetter")

    override fun publish(rejected: RejectedProductEvent) {
        val origin = rejected.origin
        val record =
            ProducerRecord<String, String>(ProductEventTopics.PRODUCT_EVENTS_DEAD_LETTER, origin.key, origin.value)
        origin.signature?.let { signature ->
            record.headers().add(ProductEventTopics.SIGNATURE_HEADER, signature.toByteArray(Charsets.UTF_8))
        }
        record.headers().add(ProductEventTopics.ORIGIN_PARTITION_HEADER, origin.partition.toString().toByteArray())
        record.headers().add(ProductEventTopics.ORIGIN_OFFSET_HEADER, origin.offset.toString().toByteArray())
        record.headers().add(ProductEventTopics.REASON_HEADER, rejected.reason.toByteArray(Charsets.UTF_8))
        try {
            kafkaTemplate.send(record).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (exception: ExecutionException) {
            throw IndexUnavailableException("the dead letter topic did not accept the record", exception)
        } catch (exception: TimeoutException) {
            throw IndexUnavailableException("the dead letter topic did not answer in time", exception)
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IndexUnavailableException("interrupted while sending to the dead letter topic", exception)
        }
        deadLetterLog.error(
            "ALERT product event moved to DLT topic={} partition={} offset={} key={}: {}",
            origin.topic,
            origin.partition,
            origin.offset,
            origin.key,
            rejected.reason,
        )
    }

    companion object {
        private const val SEND_TIMEOUT_SECONDS = 10L
    }
}
