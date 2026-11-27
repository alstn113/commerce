package com.daon.commerce.catalog.indexing.infra.kafka

import com.daon.commerce.catalog.indexing.application.port.ProductEventConsumerPort
import com.daon.commerce.catalog.indexing.infra.kafka.config.IndexingProperties
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import org.springframework.kafka.listener.MessageListenerContainer
import org.springframework.stereotype.Component
import java.util.concurrent.CopyOnWriteArrayList

@Component
class KafkaProductEventConsumerControl(
    private val kafkaListenerEndpointRegistry: KafkaListenerEndpointRegistry,
    private val indexingProperties: IndexingProperties,
) : ProductEventConsumerPort {
    private val stopped = CopyOnWriteArrayList<MessageListenerContainer>()

    override fun pause() {
        kafkaListenerEndpointRegistry.listenerContainers
            .filter { container -> container.groupId == indexingProperties.consumerGroup && container.isRunning }
            .forEach { container ->
                container.stop()
                stopped += container
            }
    }

    override fun resume() {
        stopped.forEach { container -> container.start() }
        stopped.clear()
    }
}
