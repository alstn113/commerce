package com.commerce.coupon.config

import org.apache.kafka.common.TopicPartition
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.util.backoff.ExponentialBackOff
import tools.jackson.core.JacksonException
import java.time.format.DateTimeParseException
import com.commerce.coupon.firstcome.infra.kafka.ISSUE_REQUESTS_TOPIC as PUBLISHED_ISSUE_REQUESTS_TOPIC

@Configuration(proxyBeanMethods = false)
class IssueRequestKafkaConfig {
    private val deadLetterLog = LoggerFactory.getLogger("com.commerce.coupon.DeadLetter")

    @Bean
    fun errorHandler(
        kafkaTemplate: KafkaTemplate<Any, Any>,
        consumerBackoffProperties: ConsumerBackoffProperties,
    ): DefaultErrorHandler {
        val deadLetterRecoverer =
            DeadLetterPublishingRecoverer(kafkaTemplate) { record, _ ->
                TopicPartition("${record.topic()}$DEAD_LETTER_SUFFIX", ANY_PARTITION)
            }
        val backOff =
            ExponentialBackOff(consumerBackoffProperties.initial.toMillis(), consumerBackoffProperties.multiplier)
        backOff.maxInterval = consumerBackoffProperties.max.toMillis()
        val errorHandler =
            DefaultErrorHandler(
                { record, exception ->
                    deadLetterRecoverer.accept(record, exception)
                    deadLetterLog.error(
                        "ALERT record moved to DLT topic={} partition={} offset={} key={}: {}",
                        record.topic(),
                        record.partition(),
                        record.offset(),
                        record.key(),
                        (exception.cause ?: exception).javaClass.simpleName,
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
        const val ISSUE_REQUESTS_TOPIC = PUBLISHED_ISSUE_REQUESTS_TOPIC
        const val ISSUE_REQUESTS_GROUP = "coupon-issuer"
        const val DEAD_LETTER_SUFFIX = ".DLT"
        private const val ANY_PARTITION = -1
    }
}
