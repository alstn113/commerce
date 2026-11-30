package com.commerce.catalog

import com.commerce.catalog.indexing.domain.ProductDocument
import com.commerce.catalog.indexing.domain.ProductEventOrigin
import com.commerce.catalog.indexing.domain.ProductEventRecord
import com.commerce.catalog.indexing.domain.ProductEventTopics
import com.commerce.support.InternalService
import com.commerce.support.KafkaSupport
import com.commerce.support.MessageSignature
import com.commerce.support.TestClock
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
        occurredAt: Instant = TestClock.instant(),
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
        occurredAt: Instant = TestClock.instant(),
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
            secret = InternalService.TOKEN,
            topic = ProductEventTopics.PRODUCT_EVENTS,
            key = key,
            value = value,
        ),
    ) {
        val headers = signature?.let { signed -> mapOf(MessageSignature.HEADER to signed) }.orEmpty()
        KafkaSupport.send(topic = ProductEventTopics.PRODUCT_EVENTS, key = key, value = value, headers = headers)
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
