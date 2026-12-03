package com.commerce.catalog.indexing.presentation.consumer.dto

import com.commerce.catalog.indexing.application.exception.InvalidProductEventException
import com.commerce.catalog.indexing.domain.ProductDocument
import com.commerce.catalog.indexing.domain.ProductEventOrigin
import com.commerce.catalog.indexing.domain.ProductEventRecord
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.time.Instant

@JsonIgnoreProperties(ignoreUnknown = true)
data class ProductEventMessage(
    val schemaVersion: Int,
    val type: String,
    val eventId: String,
    val productId: Long,
    val version: Long,
    val occurredAt: Instant,
    val data: Data,
) {
    fun toRecord(origin: ProductEventOrigin): ProductEventRecord {
        requireSupportedSchemaVersion()
        if (type.isBlank() || eventId.isBlank() || eventId.length > EVENT_ID_MAX_LENGTH) {
            throw InvalidProductEventException("event type or id is outside the accepted shape")
        }
        if (productId < 1 || version !in 1..MAX_VERSION) {
            throw InvalidProductEventException("event product id or version is outside the accepted range")
        }
        if (origin.key != productId.toString()) {
            throw InvalidProductEventException("event key does not match its product id")
        }
        if (data.name.isBlank() || data.name.length > NAME_MAX_LENGTH) {
            throw InvalidProductEventException("event name is outside the accepted range")
        }
        if (data.category.isBlank() || data.category.length > CATEGORY_MAX_LENGTH) {
            throw InvalidProductEventException("event category is outside the accepted range")
        }
        if (data.status.isBlank() || data.status.length > STATUS_MAX_LENGTH || data.price < 0) {
            throw InvalidProductEventException("event status or price is outside the accepted range")
        }
        return ProductEventRecord(
            document = ProductDocument(
                productId = productId,
                version = version,
                name = data.name,
                category = data.category,
                price = data.price,
                status = data.status,
                occurredAt = occurredAt,
            ),
            origin = origin,
        )
    }

    private fun requireSupportedSchemaVersion() {
        if (schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            throw InvalidProductEventException("event schemaVersion is not supported")
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Data(
        val name: String,
        val category: String,
        val price: Long,
        val status: String,
    )

    companion object {
        const val SUPPORTED_SCHEMA_VERSION = 1
        const val EVENT_ID_MAX_LENGTH = 36
        const val NAME_MAX_LENGTH = 100
        const val CATEGORY_MAX_LENGTH = 40
        const val STATUS_MAX_LENGTH = 20
        const val MAX_VERSION = 9_007_199_254_740_991L
    }
}
