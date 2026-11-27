package com.daon.commerce.system.support

import org.apache.kafka.clients.consumer.ConsumerConfig
import org.apache.kafka.clients.consumer.ConsumerRecord
import org.apache.kafka.clients.consumer.KafkaConsumer
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.serialization.StringDeserializer
import java.time.Duration

class TopicReader(topic: String) : AutoCloseable {
    private val consumer =
        KafkaConsumer<String, String>(
            mapOf(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG to Env.kafka.bootstrapServers,
                ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG to false,
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG to StringDeserializer::class.java,
            ),
        )
    private val records = mutableListOf<ConsumerRecord<String, String>>()

    init {
        val partitions =
            consumer
                .partitionsFor(topic)
                .map { partitionInfo -> TopicPartition(topic, partitionInfo.partition()) }
        consumer.assign(partitions)
        consumer.seekToEnd(partitions)
        partitions.forEach { partition -> consumer.position(partition) }
    }

    fun valuesOf(
        key: String,
        count: Int,
        timeout: Duration = DEFAULT_TIMEOUT,
    ): List<String> {
        return recordsOf(key = key, count = count, timeout = timeout).map { record -> record.value() }
    }

    fun recordsOf(
        key: String,
        count: Int,
        timeout: Duration = DEFAULT_TIMEOUT,
    ): List<ConsumerRecord<String, String>> {
        val matched = collect(key = key, count = count, timeout = timeout)
        check(matched.size >= count) {
            "expected $count records of key $key within $timeout but got ${matched.size}"
        }
        return matched
    }

    fun valuesWithin(
        key: String,
        timeout: Duration,
    ): List<String> {
        return collect(key = key, count = Int.MAX_VALUE, timeout = timeout).map { record -> record.value() }
    }

    private fun collect(
        key: String,
        count: Int,
        timeout: Duration,
    ): List<ConsumerRecord<String, String>> {
        val deadline = System.nanoTime() + timeout.toNanos()
        while (true) {
            consumer.poll(Duration.ofMillis(POLL_MILLIS)).forEach { record -> records += record }
            val matched = records.filter { record -> record.key() == key }
            if (matched.size >= count || System.nanoTime() > deadline) {
                return matched
            }
        }
    }

    override fun close() {
        consumer.close()
    }

    companion object {
        private const val POLL_MILLIS = 200L
        private val DEFAULT_TIMEOUT: Duration = Duration.ofSeconds(15)
    }
}
