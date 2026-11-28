package com.daon.commerce.notification.config

import com.daon.commerce.notification.application.exception.InvalidOrderEventMessageException
import org.apache.kafka.clients.admin.NewTopic
import org.apache.kafka.common.TopicPartition
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.TopicBuilder
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.util.backoff.ExponentialBackOff
import tools.jackson.core.JacksonException

@Configuration
class KafkaConsumerConfig {
    private val deadLetterLog = LoggerFactory.getLogger("com.daon.commerce.notification.DeadLetter")

    @Bean
    fun errorHandler(kafkaTemplate: KafkaTemplate<Any, Any>): DefaultErrorHandler {
        val deadLetterPublishingRecoverer = DeadLetterPublishingRecoverer(kafkaTemplate) { record, _ ->
            TopicPartition("${record.topic()}$DEAD_LETTER_SUFFIX", ANY_PARTITION)
        }
        val backOff = ExponentialBackOff(INITIAL_BACKOFF_MILLIS, BACKOFF_MULTIPLIER).apply {
            maxInterval = MAX_BACKOFF_MILLIS
        }
        val errorHandler = DefaultErrorHandler(
            { record, exception ->
                deadLetterPublishingRecoverer.accept(record, exception)
                deadLetterLog.error(
                    "ALERT event moved to DLT topic={} partition={} offset={} key={}: {}",
                    record.topic(),
                    record.partition(),
                    record.offset(),
                    record.key(),
                    exception.message,
                )
            },
            backOff,
        )
        errorHandler.addNotRetryableExceptions(
            JacksonException::class.java,
            IllegalArgumentException::class.java,
            InvalidOrderEventMessageException::class.java,
        )
        return errorHandler
    }

    @Bean
    fun deadLetterTopic(): NewTopic {
        return TopicBuilder.name("$ORDER_EVENTS_TOPIC$DEAD_LETTER_SUFFIX")
            .partitions(DEAD_LETTER_PARTITIONS)
            .replicas(1)
            .build()
    }

    companion object {
        const val ORDER_EVENTS_TOPIC = "order-events"
        const val DEAD_LETTER_SUFFIX = ".DLT"
        private const val ANY_PARTITION = -1
        private const val DEAD_LETTER_PARTITIONS = 3
        private const val INITIAL_BACKOFF_MILLIS = 500L
        private const val BACKOFF_MULTIPLIER = 2.0
        private const val MAX_BACKOFF_MILLIS = 30_000L
    }
}
