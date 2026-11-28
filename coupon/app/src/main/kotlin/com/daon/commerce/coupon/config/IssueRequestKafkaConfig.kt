package com.daon.commerce.coupon.config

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
import java.time.format.DateTimeParseException
import com.daon.commerce.coupon.firstcome.infra.kafka.ISSUE_REQUESTS_TOPIC as PUBLISHED_ISSUE_REQUESTS_TOPIC

@Configuration
class IssueRequestKafkaConfig {
    @Bean
    fun issueRequestsTopic(): NewTopic {
        return TopicBuilder.name(ISSUE_REQUESTS_TOPIC).partitions(PARTITIONS).replicas(1).build()
    }

    @Bean
    fun issueRequestsDeadLetterTopic(): NewTopic {
        return TopicBuilder.name("$ISSUE_REQUESTS_TOPIC$DEAD_LETTER_SUFFIX").partitions(PARTITIONS).replicas(1).build()
    }

    @Bean
    fun errorHandler(kafkaTemplate: KafkaTemplate<Any, Any>): DefaultErrorHandler {
        val deadLetterRecoverer =
            DeadLetterPublishingRecoverer(kafkaTemplate) { record, _ ->
                TopicPartition("${record.topic()}$DEAD_LETTER_SUFFIX", -1)
            }
        val log = LoggerFactory.getLogger("com.daon.commerce.coupon.DeadLetter")
        val backOff = ExponentialBackOff(INITIAL_BACKOFF_MILLIS, BACKOFF_MULTIPLIER)
        backOff.maxInterval = MAX_BACKOFF_MILLIS
        val errorHandler =
            DefaultErrorHandler(
                { record, exception ->
                    deadLetterRecoverer.accept(record, exception)
                    log.error(
                        "ALERT record moved to DLT topic={} key={} offset={}: {}",
                        record.topic(),
                        record.key(),
                        record.offset(),
                        exception.message,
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
        const val DEAD_LETTER_SUFFIX = ".DLT"
        private const val PARTITIONS = 3
        private const val INITIAL_BACKOFF_MILLIS = 500L
        private const val BACKOFF_MULTIPLIER = 2.0
        private const val MAX_BACKOFF_MILLIS = 30_000L
    }
}
