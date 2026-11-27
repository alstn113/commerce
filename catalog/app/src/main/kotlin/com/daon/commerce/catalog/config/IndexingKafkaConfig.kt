package com.daon.commerce.catalog.config

import com.daon.commerce.catalog.indexing.application.port.MessageSignerPort
import com.daon.commerce.catalog.indexing.domain.ProductEventTopics
import com.daon.commerce.catalog.indexing.infra.kafka.HmacMessageSigner
import org.apache.kafka.clients.admin.NewTopic
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory
import org.springframework.kafka.config.TopicBuilder
import org.springframework.kafka.core.ConsumerFactory
import org.springframework.kafka.listener.ContainerProperties
import org.springframework.kafka.listener.DefaultErrorHandler
import org.springframework.util.backoff.ExponentialBackOff

@Configuration
class IndexingKafkaConfig {
    @Bean
    fun productEventsDeadLetterTopic(): NewTopic {
        return TopicBuilder
            .name(ProductEventTopics.PRODUCT_EVENTS_DEAD_LETTER)
            .partitions(DEAD_LETTER_PARTITIONS)
            .replicas(1)
            .build()
    }

    @Bean
    fun messageSignerPort(internalServiceProperties: InternalServiceProperties): MessageSignerPort {
        return HmacMessageSigner(internalServiceProperties.internalServiceToken)
    }

    @Bean
    fun indexingKafkaListenerContainerFactory(
        consumerFactory: ConsumerFactory<Any, Any>,
    ): ConcurrentKafkaListenerContainerFactory<Any, Any> {
        val factory = ConcurrentKafkaListenerContainerFactory<Any, Any>()
        factory.setConsumerFactory(consumerFactory)
        factory.setBatchListener(true)
        factory.containerProperties.ackMode = ContainerProperties.AckMode.MANUAL
        factory.containerProperties.shutdownTimeout = SHUTDOWN_TIMEOUT_MILLIS
        factory.setCommonErrorHandler(retryForever())
        return factory
    }

    private fun retryForever(): DefaultErrorHandler {
        val backOff = ExponentialBackOff(INITIAL_BACKOFF_MILLIS, BACKOFF_MULTIPLIER).apply {
            maxInterval = MAX_BACKOFF_MILLIS
        }
        return DefaultErrorHandler(backOff)
    }

    companion object {
        const val INDEXING_CONTAINER_FACTORY = "indexingKafkaListenerContainerFactory"
        private const val DEAD_LETTER_PARTITIONS = 3
        private const val SHUTDOWN_TIMEOUT_MILLIS = 30_000L
        private const val INITIAL_BACKOFF_MILLIS = 500L
        private const val BACKOFF_MULTIPLIER = 2.0
        private const val MAX_BACKOFF_MILLIS = 30_000L
    }
}
