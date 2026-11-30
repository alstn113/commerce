package com.commerce.support

import org.apache.kafka.clients.admin.AdminClient
import org.apache.kafka.clients.admin.NewTopic
import org.apache.kafka.clients.admin.OffsetSpec
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.TopicPartition
import org.apache.kafka.common.serialization.StringSerializer
import org.springframework.kafka.config.KafkaListenerEndpointRegistry
import java.time.Duration

object KafkaSupport {
    private val partitionWaitTimeout = Duration.ofSeconds(60)
    private const val PARTITION_WAIT_MILLIS = 200L

    fun createTopic(topic: String, partitions: Int) {
        AdminClient.create(mapOf("bootstrap.servers" to Containers.kafka.bootstrapServers)).use { admin ->
            if (topic !in admin.listTopics().names().get()) {
                admin.createTopics(listOf(NewTopic(topic, partitions, 1))).all().get()
            }
        }
    }

    fun send(
        topic: String,
        key: String,
        value: String,
        headers: Map<String, String> = emptyMap(),
    ) {
        val config = mapOf(
            "bootstrap.servers" to Containers.kafka.bootstrapServers,
            "key.serializer" to StringSerializer::class.java,
            "value.serializer" to StringSerializer::class.java,
        )
        val record = ProducerRecord(topic, key, value)
        headers.forEach { (name, headerValue) -> record.headers().add(name, headerValue.toByteArray(Charsets.UTF_8)) }
        KafkaProducer<String, String>(config).use { producer -> producer.send(record).get() }
    }

    fun consumerLag(groupId: String, topic: String): Long {
        return AdminClient.create(mapOf("bootstrap.servers" to Containers.kafka.bootstrapServers)).use { admin ->
            val committed = admin.listConsumerGroupOffsets(groupId).partitionsToOffsetAndMetadata().get()
            val partitions = admin
                .describeTopics(listOf(topic))
                .allTopicNames()
                .get()
                .getValue(topic)
                .partitions()
                .map { partitionInfo -> TopicPartition(topic, partitionInfo.partition()) }
            val endOffsets = admin.listOffsets(partitions.associateWith { OffsetSpec.latest() }).all().get()
            partitions.sumOf { partition ->
                endOffsets.getValue(partition).offset() - (committed[partition]?.offset() ?: 0)
            }
        }
    }

    fun awaitAssignedPartitions(registry: KafkaListenerEndpointRegistry, expectedPartitions: Int) {
        val deadline = System.nanoTime() + partitionWaitTimeout.toNanos()
        while (assignedPartitionCount(registry) < expectedPartitions && System.nanoTime() < deadline) {
            Thread.sleep(PARTITION_WAIT_MILLIS)
        }
        check(assignedPartitionCount(registry) >= expectedPartitions) {
            "expected $expectedPartitions assigned partitions within $partitionWaitTimeout " +
                "but got ${assignedPartitionCount(registry)}"
        }
    }

    private fun assignedPartitionCount(registry: KafkaListenerEndpointRegistry): Int {
        return registry.listenerContainers.sumOf { container -> container.assignedPartitions?.size ?: 0 }
    }
}
