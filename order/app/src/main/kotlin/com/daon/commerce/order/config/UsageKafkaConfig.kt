package com.daon.commerce.order.config

import com.daon.commerce.order.outbox.application.port.MessageSignerPort
import com.daon.commerce.order.outbox.infra.kafka.HmacMessageSigner
import com.daon.commerce.order.outbox.infra.kafka.USAGE_COMMANDS_TOPIC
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

@Configuration
class UsageKafkaConfig {
    private val deadLetterLog = LoggerFactory.getLogger("com.daon.commerce.order.DeadLetter")

    @Bean
    fun usageCommandsTopic(): NewTopic {
        return TopicBuilder.name(USAGE_COMMANDS_TOPIC).partitions(PARTITIONS).replicas(1).build()
    }

    @Bean
    fun usageResultsDeadLetterTopic(): NewTopic {
        return TopicBuilder
            .name("$USAGE_RESULTS_TOPIC$DEAD_LETTER_SUFFIX")
            .partitions(PARTITIONS)
            .replicas(1)
            .build()
    }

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
                    "ALERT record moved to DLT topic={} partition={} offset={} key={}: {}",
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
            DateTimeParseException::class.java,
        )
        return errorHandler
    }

    @Bean
    fun messageSignerPort(commerceProperties: CommerceProperties): MessageSignerPort {
        return HmacMessageSigner(commerceProperties.internalServiceToken)
    }

    companion object {
        const val USAGE_RESULTS_TOPIC = "coupon-usage-results"
        const val USAGE_RESULTS_GROUP = "order-coupon-results"
        const val DEAD_LETTER_SUFFIX = ".DLT"
        private const val PARTITIONS = 3
        private const val ANY_PARTITION = -1
        private const val INITIAL_BACKOFF_MILLIS = 500L
        private const val BACKOFF_MULTIPLIER = 2.0
        private const val MAX_BACKOFF_MILLIS = 30_000L
    }
}
