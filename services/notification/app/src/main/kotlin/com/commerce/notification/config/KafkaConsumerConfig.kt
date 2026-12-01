package com.commerce.notification.config

import com.commerce.notification.application.exception.InvalidOrderEventMessageException
import org.apache.kafka.common.TopicPartition
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.NestedExceptionUtils
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.util.backoff.ExponentialBackOff
import tools.jackson.core.JacksonException

@Configuration
class KafkaConsumerConfig {
    private val deadLetterLog = LoggerFactory.getLogger("com.commerce.notification.DeadLetter")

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
                    NestedExceptionUtils.getMostSpecificCause(exception).javaClass.simpleName,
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

    companion object {
        const val ORDER_EVENTS_TOPIC = "order-events"
        const val DEAD_LETTER_SUFFIX = ".DLT"
        private const val ANY_PARTITION = -1
        private const val INITIAL_BACKOFF_MILLIS = 500L
        private const val BACKOFF_MULTIPLIER = 2.0
        private const val MAX_BACKOFF_MILLIS = 30_000L
    }
}
