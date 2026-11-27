package com.daon.commerce.catalog.config

import com.daon.commerce.catalog.ranking.application.exception.InvalidOrderSaleException
import org.apache.kafka.clients.admin.NewTopic
import org.apache.kafka.common.TopicPartition
import org.slf4j.LoggerFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory
import org.springframework.kafka.config.TopicBuilder
import org.springframework.kafka.core.ConsumerFactory
import org.springframework.kafka.core.KafkaTemplate
import org.springframework.kafka.listener.ContainerProperties
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.util.backoff.ExponentialBackOff
import tools.jackson.core.JacksonException

@Configuration
class RankingKafkaConfig {
    private val deadLetterLog = LoggerFactory.getLogger("com.daon.commerce.catalog.ranking.DeadLetter")

    @Bean
    fun orderEventsRankingDeadLetterTopic(): NewTopic {
        return TopicBuilder
            .name(ORDER_EVENTS_DEAD_LETTER_TOPIC)
            .partitions(DEAD_LETTER_PARTITIONS)
            .replicas(1)
            .build()
    }

    @Bean
    fun rankingKafkaListenerContainerFactory(
        consumerFactory: ConsumerFactory<Any, Any>,
        kafkaTemplate: KafkaTemplate<Any, Any>,
    ): ConcurrentKafkaListenerContainerFactory<Any, Any> {
        val factory = ConcurrentKafkaListenerContainerFactory<Any, Any>()
        factory.setConsumerFactory(consumerFactory)
        factory.containerProperties.ackMode = ContainerProperties.AckMode.MANUAL
        factory.setCommonErrorHandler(errorHandler(kafkaTemplate))
        return factory
    }

    private fun errorHandler(kafkaTemplate: KafkaTemplate<Any, Any>): DefaultErrorHandler {
        val deadLetterPublishingRecoverer = DeadLetterPublishingRecoverer(kafkaTemplate) { _, _ ->
            TopicPartition(ORDER_EVENTS_DEAD_LETTER_TOPIC, ANY_PARTITION)
        }
        val backOff = ExponentialBackOff(INITIAL_BACKOFF_MILLIS, BACKOFF_MULTIPLIER).apply {
            maxInterval = MAX_BACKOFF_MILLIS
        }
        val errorHandler = DefaultErrorHandler(
            { record, exception ->
                deadLetterLog.error(
                    "ALERT order event moved to DLT topic={} partition={} offset={} key={}: {}",
                    record.topic(),
                    record.partition(),
                    record.offset(),
                    record.key(),
                    exception.message,
                )
                deadLetterPublishingRecoverer.accept(record, exception)
            },
            backOff,
        )
        errorHandler.addNotRetryableExceptions(
            JacksonException::class.java,
            IllegalArgumentException::class.java,
            InvalidOrderSaleException::class.java,
        )
        return errorHandler
    }

    companion object {
        const val ORDER_EVENTS_TOPIC = "order-events"
        const val ORDER_EVENTS_DEAD_LETTER_TOPIC = "order-events.catalog-ranking.DLT"
        const val RANKING_CONTAINER_FACTORY = "rankingKafkaListenerContainerFactory"
        private const val ANY_PARTITION = -1
        private const val DEAD_LETTER_PARTITIONS = 3
        private const val INITIAL_BACKOFF_MILLIS = 500L
        private const val BACKOFF_MULTIPLIER = 2.0
        private const val MAX_BACKOFF_MILLIS = 30_000L
    }
}
