package com.commerce.order.config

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
import java.time.format.DateTimeParseException

@Configuration(proxyBeanMethods = false)
class UsageKafkaConfig {
    private val deadLetterLog = LoggerFactory.getLogger("com.commerce.order.DeadLetter")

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
                    "ALERT record moved to DLT topic={} partition={} offset={} key={} cause={}",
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
            DateTimeParseException::class.java,
        )
        return errorHandler
    }

    companion object {
        const val USAGE_RESULTS_TOPIC = "coupon-usage-results"
        const val USAGE_RESULTS_GROUP = "order-coupon-results"
        const val DEAD_LETTER_SUFFIX = ".DLT"
        private const val ANY_PARTITION = -1
        private const val INITIAL_BACKOFF_MILLIS = 500L
        private const val BACKOFF_MULTIPLIER = 2.0
        private const val MAX_BACKOFF_MILLIS = 30_000L
    }
}
