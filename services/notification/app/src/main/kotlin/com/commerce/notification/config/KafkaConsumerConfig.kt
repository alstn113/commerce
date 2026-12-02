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

@Configuration(proxyBeanMethods = false)
class KafkaConsumerConfig {
    private val deadLetterLog = LoggerFactory.getLogger("com.commerce.notification.DeadLetter")

    @Bean
    fun errorHandler(
        kafkaTemplate: KafkaTemplate<Any, Any>,
        notificationProperties: NotificationProperties,
    ): DefaultErrorHandler {
        val deadLetterPublishingRecoverer = DeadLetterPublishingRecoverer(kafkaTemplate) { record, _ ->
            TopicPartition("${record.topic()}$DEAD_LETTER_SUFFIX", ANY_PARTITION)
        }
        val consumerBackoff = notificationProperties.consumerBackoff
        val backOff = ExponentialBackOff(consumerBackoff.initial.toMillis(), BACKOFF_MULTIPLIER).apply {
            maxInterval = consumerBackoff.max.toMillis()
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
        private const val BACKOFF_MULTIPLIER = 2.0
    }
}
