package com.commerce.catalog.indexing.infra

import com.commerce.catalog.indexing.application.exception.ConsumerStopTimeoutException
import com.commerce.catalog.indexing.infra.kafka.KafkaProductEventConsumerControl
import com.commerce.catalog.indexing.infra.kafka.config.IndexingProperties
import com.commerce.support.Containers
import com.commerce.support.eventually
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.apache.kafka.clients.admin.AdminClient
import org.apache.kafka.clients.admin.NewTopic
import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringDeserializer
import org.apache.kafka.common.serialization.StringSerializer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import org.springframework.kafka.core.DefaultKafkaConsumerFactory
import org.springframework.kafka.listener.ContainerProperties
import org.springframework.kafka.listener.KafkaMessageListenerContainer
import org.springframework.kafka.listener.MessageListener
import java.time.Duration
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class KafkaProductEventConsumerControlIT {
    private val group = "control-it-${UUID.randomUUID()}"
    private val inFlight = CountDownLatch(1)
    private val release = CountDownLatch(1)
    private val finished = AtomicBoolean(false)
    private var container: KafkaMessageListenerContainer<String, String>? = null

    @AfterEach
    fun stopListener() {
        release.countDown()
        container?.stop()
    }

    @Test
    fun `처리 중인 메시지가 끝나야 pause가 돌아오고 resume하면 소비가 다시 시작된다`() {
        val listener = startListenerWithOneMessage()
        val control = controlOver(listener, stopTimeout = Duration.ofSeconds(30))
        val executor = Executors.newSingleThreadExecutor()

        val pausing = executor.submit { control.pause() }
        eventually(timeoutMillis = EVENTUALLY_TIMEOUT_MILLIS) { listener.isRunning shouldBe false }
        pausing.isDone shouldBe false
        finished.get() shouldBe false
        release.countDown()
        pausing.get(30, TimeUnit.SECONDS)
        executor.shutdown()

        finished.get() shouldBe true
        control.resume()
        eventually(timeoutMillis = EVENTUALLY_TIMEOUT_MILLIS) { listener.isRunning shouldBe true }
    }

    @Test
    fun `처리가 기한을 넘기면 pause는 실패하고 그동안 스캔 같은 후속 작업이 시작되지 않는다`() {
        val listener = startListenerWithOneMessage()
        val control = controlOver(listener, stopTimeout = Duration.ofSeconds(1))

        shouldThrow<ConsumerStopTimeoutException> { control.pause() }

        finished.get() shouldBe false
        control.resume()
        release.countDown()
        eventually(timeoutMillis = EVENTUALLY_TIMEOUT_MILLIS) { listener.isRunning shouldBe true }
    }

    private fun startListenerWithOneMessage(): KafkaMessageListenerContainer<String, String> {
        val topic = "control-it-${UUID.randomUUID()}"
        AdminClient.create(mapOf<String, Any>("bootstrap.servers" to Containers.kafka.bootstrapServers)).use { admin ->
            admin.createTopics(listOf(NewTopic(topic, 1, 1))).all().get()
        }
        val properties = ContainerProperties(topic)
        properties.setGroupId(group)
        properties.setMessageListener(
            MessageListener<String, String> {
                inFlight.countDown()
                release.await(60, TimeUnit.SECONDS)
                finished.set(true)
            },
        )
        val consumerFactory = DefaultKafkaConsumerFactory<String, String>(
            mapOf(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to Containers.kafka.bootstrapServers,
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG to "earliest",
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG to false,
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java,
            ),
        )
        val listener = KafkaMessageListenerContainer(consumerFactory, properties)
        container = listener
        listener.start()
        KafkaProducer<String, String>(
            mapOf(
                "bootstrap.servers" to Containers.kafka.bootstrapServers,
                "key.serializer" to StringSerializer::class.java.name,
                "value.serializer" to StringSerializer::class.java.name,
            ),
        ).use { producer -> producer.send(ProducerRecord(topic, "1", "event")).get() }
        inFlight.await(30, TimeUnit.SECONDS) shouldBe true
        return listener
    }

    private fun controlOver(
        listener: KafkaMessageListenerContainer<String, String>,
        stopTimeout: Duration,
    ): KafkaProductEventConsumerControl {
        val registry = mockk<KafkaListenerEndpointRegistry>()
        every { registry.listenerContainers } returns listOf(listener)
        return KafkaProductEventConsumerControl(
            kafkaListenerEndpointRegistry = registry,
            indexingProperties = IndexingProperties(consumerGroup = group, consumerStopTimeout = stopTimeout),
        )
    }

    companion object {
        private const val EVENTUALLY_TIMEOUT_MILLIS = 30_000L
    }
}
