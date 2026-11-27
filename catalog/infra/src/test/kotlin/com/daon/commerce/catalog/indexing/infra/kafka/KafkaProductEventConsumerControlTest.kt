package com.daon.commerce.catalog.indexing.infra.kafka

import com.daon.commerce.catalog.indexing.application.exception.ConsumerStopTimeoutException
import com.daon.commerce.catalog.indexing.infra.kafka.config.IndexingProperties
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import org.springframework.kafka.listener.MessageListenerContainer
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class KafkaProductEventConsumerControlTest :
    DescribeSpec({
        fun containerOf(
            group: String,
            running: Boolean = true,
        ): MessageListenerContainer {
            val container = mockk<MessageListenerContainer>(relaxed = true)
            every { container.groupId } returns group
            every { container.isRunning } returns running
            return container
        }

        fun controlOver(
            containers: List<MessageListenerContainer>,
            stopTimeout: Duration,
        ): KafkaProductEventConsumerControl {
            val registry = mockk<KafkaListenerEndpointRegistry>()
            every { registry.listenerContainers } returns containers
            return KafkaProductEventConsumerControl(
                kafkaListenerEndpointRegistry = registry,
                indexingProperties = IndexingProperties(consumerGroup = "indexer", consumerStopTimeout = stopTimeout),
            )
        }

        describe("상품 사건 소비 제어") {
            it("정지가 끝났다는 콜백이 모두 올 때까지 pause는 돌아오지 않는다") {
                val first = containerOf("indexer")
                val second = containerOf("indexer")
                val callbacks = CopyOnWriteArrayList<Runnable>()
                val requested = CountDownLatch(2)
                listOf(first, second).forEach { container ->
                    every { container.stop(any<Runnable>()) } answers {
                        callbacks += firstArg<Runnable>()
                        requested.countDown()
                    }
                }
                val control = controlOver(listOf(first, second), Duration.ofSeconds(10))
                val pool = Executors.newSingleThreadExecutor()

                val pausing = pool.submit { control.pause() }
                requested.await(5, TimeUnit.SECONDS) shouldBe true
                callbacks.first().run()
                pausing.isDone shouldBe false
                callbacks.last().run()

                pausing.get(5, TimeUnit.SECONDS)
                pool.shutdown()
            }

            it("정지가 기한 안에 끝나지 않으면 예외를 던지고 resume은 멈추려던 컨테이너를 다시 시작한다") {
                val stuck = containerOf("indexer")
                every { stuck.stop(any<Runnable>()) } returns Unit
                val control = controlOver(listOf(stuck), Duration.ofMillis(100))

                shouldThrow<ConsumerStopTimeoutException> { control.pause() }
                control.resume()

                verify(exactly = 1) { stuck.start() }
            }

            it("다른 그룹이거나 이미 멈춘 컨테이너는 건드리지 않는다") {
                val other = containerOf("other-group")
                val idle = containerOf("indexer", running = false)
                val own = containerOf("indexer")
                every { own.stop(any<Runnable>()) } answers { firstArg<Runnable>().run() }
                val control = controlOver(listOf(other, idle, own), Duration.ofSeconds(5))

                control.pause()
                control.resume()

                verify(exactly = 0) { other.stop(any<Runnable>()) }
                verify(exactly = 0) { idle.stop(any<Runnable>()) }
                verify(exactly = 1) { own.stop(any<Runnable>()) }
                verify(exactly = 0) { other.start() }
                verify(exactly = 0) { idle.start() }
                verify(exactly = 1) { own.start() }
            }
        }
    })
