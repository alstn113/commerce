package com.daon.commerce.catalog.indexing.infra.kafka

import com.daon.commerce.catalog.indexing.application.ProductEventConsumerControl
import com.daon.commerce.catalog.indexing.application.exception.ConsumerStopTimeoutException
import com.daon.commerce.catalog.indexing.infra.kafka.config.IndexingProperties
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import org.springframework.kafka.listener.MessageListenerContainer
import org.springframework.stereotype.Component
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@Component
class KafkaProductEventConsumerControl(
    private val kafkaListenerEndpointRegistry: KafkaListenerEndpointRegistry,
    private val indexingProperties: IndexingProperties,
) : ProductEventConsumerControl {
    private val stopped = CopyOnWriteArrayList<MessageListenerContainer>()

    override fun pause() {
        val running = kafkaListenerEndpointRegistry.listenerContainers.filter { container ->
            container.groupId == indexingProperties.consumerGroup && container.isRunning
        }
        val completion = CountDownLatch(running.size)
        running.forEach { container ->
            stopped += container
            container.stop { completion.countDown() }
        }
        if (!awaitStopped(completion)) {
            throw ConsumerStopTimeoutException(
                "the product event consumers did not finish within ${indexingProperties.consumerStopTimeout}",
            )
        }
    }

    override fun resume() {
        stopped.forEach { container -> container.start() }
        stopped.clear()
    }

    private fun awaitStopped(completion: CountDownLatch): Boolean {
        try {
            return completion.await(indexingProperties.consumerStopTimeout.toMillis(), TimeUnit.MILLISECONDS)
        } catch (exception: InterruptedException) {
            Thread.currentThread().interrupt()
            throw ConsumerStopTimeoutException("interrupted while waiting for the consumers to stop", exception)
        }
    }
}
