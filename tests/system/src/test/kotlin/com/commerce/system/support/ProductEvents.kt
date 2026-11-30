package com.commerce.system.support

import com.commerce.catalog.indexing.domain.ProductDocument
import com.commerce.catalog.indexing.domain.ProductEventOrigin
import com.commerce.catalog.indexing.domain.ProductEventRecord
import com.commerce.catalog.indexing.domain.ProductEventTopics
import org.apache.kafka.clients.producer.KafkaProducer
import org.apache.kafka.clients.producer.ProducerRecord
import org.apache.kafka.common.serialization.StringSerializer
import tools.jackson.module.kotlin.jacksonObjectMapper
import java.time.Instant
import java.util.UUID

object ProductEvents {
    private val objectMapper = jacksonObjectMapper()

    fun record(
        productId: Long,
        version: Long = 1,
        name: String = "상품 $productId",
        category: String = "cat-001",
        price: Long = 10_000,
        status: String = "ON_SALE",
        occurredAt: Instant = Instant.now(),
    ): ProductEventRecord {
        return ProductEventRecord(
            document = ProductDocument(
                productId = productId,
                version = version,
                name = name,
                category = category,
                price = price,
                status = status,
                occurredAt = occurredAt,
            ),
            origin = ProductEventOrigin(
                topic = ProductEventTopics.PRODUCT_EVENTS,
                partition = 0,
                offset = 0,
                key = productId.toString(),
                value = null,
                signature = null,
            ),
        )
    }

    fun json(
        productId: Long,
        version: Long = 1,
        name: String = "상품 $productId",
        category: String = "cat-001",
        price: Long = 10_000,
        status: String = "ON_SALE",
        type: String = "PRODUCT_UPDATED",
        occurredAt: Instant = Instant.now(),
        schemaVersion: Int = 1,
    ): String {
        val node = objectMapper.createObjectNode()
        node.put("schemaVersion", schemaVersion)
        node.put("type", type)
        node.put("eventId", UUID.randomUUID().toString())
        node.put("productId", productId)
        node.put("version", version)
        node.put("occurredAt", occurredAt.toString())
        val data = node.putObject("data")
        data.put("name", name)
        data.put("category", category)
        data.put("price", price)
        data.put("status", status)
        return node.toString()
    }

    fun send(
        key: String,
        value: String,
        signature: String? = MessageSignature.of(
            secret = Env.internalServiceToken,
            topic = ProductEventTopics.PRODUCT_EVENTS,
            key = key,
            value = value,
        ),
    ) {
        KafkaProducer<String, String>(
            mapOf(
                "bootstrap.servers" to Env.kafka.bootstrapServers,
                "key.serializer" to StringSerializer::class.java.name,
                "value.serializer" to StringSerializer::class.java.name,
            ),
        ).use { producer ->
            val record = ProducerRecord(ProductEventTopics.PRODUCT_EVENTS, key, value)
            if (signature != null) {
                record.headers().add(MessageSignature.HEADER, signature.toByteArray(Charsets.UTF_8))
            }
            producer.send(record).get()
        }
    }

    fun sendEvent(
        productId: Long,
        version: Long = 1,
        name: String = "상품 $productId",
        category: String = "cat-001",
        price: Long = 10_000,
        status: String = "ON_SALE",
        type: String = "PRODUCT_UPDATED",
    ) {
        send(
            key = productId.toString(),
            value = json(
                productId = productId,
                version = version,
                name = name,
                category = category,
                price = price,
                status = status,
                type = type,
            ),
        )
    }
}
