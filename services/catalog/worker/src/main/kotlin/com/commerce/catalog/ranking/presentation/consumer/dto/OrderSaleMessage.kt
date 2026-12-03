package com.commerce.catalog.ranking.presentation.consumer.dto

import com.commerce.catalog.ranking.application.dto.ApplyOrderEventCommand
import com.commerce.catalog.ranking.application.exception.InvalidOrderSaleException
import com.commerce.catalog.ranking.domain.SaleDirection
import com.commerce.catalog.ranking.domain.SoldItem
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo
import java.time.Instant

@JsonIgnoreProperties(ignoreUnknown = true)
data class OrderSaleMessage(
    val schemaVersion: Int,
    val eventId: String,
    val type: String,
    @JsonTypeInfo(
        use = JsonTypeInfo.Id.NAME,
        include = JsonTypeInfo.As.EXTERNAL_PROPERTY,
        property = "type",
        visible = true,
        defaultImpl = Void::class,
    )
    val data: Data?,
) {
    fun toCommand(): ApplyOrderEventCommand? {
        if (schemaVersion != SUPPORTED_SCHEMA_VERSION) {
            throw InvalidOrderSaleException("event $eventId schemaVersion $schemaVersion is not supported")
        }
        val sale = data ?: return null
        if (eventId.isBlank() || eventId.length > EVENT_ID_MAX_LENGTH) {
            throw InvalidOrderSaleException("event id must be 1 to $EVENT_ID_MAX_LENGTH characters")
        }
        val items = sale.items
        if (items != null && items.size > MAX_ITEMS) {
            throw InvalidOrderSaleException("event $eventId has more than $MAX_ITEMS items")
        }
        return ApplyOrderEventCommand(
            eventId = eventId,
            direction = sale.direction,
            paidAt = sale.paidAt,
            items = items?.map { item -> item.toSoldItem(eventId) },
        )
    }

    @JsonSubTypes(
        JsonSubTypes.Type(value = Paid::class, name = "ORDER_PAID"),
        JsonSubTypes.Type(value = PartiallyCanceled::class, name = "ORDER_PARTIALLY_CANCELED"),
        JsonSubTypes.Type(value = Canceled::class, name = "ORDER_CANCELED"),
    )
    @JsonIgnoreProperties(ignoreUnknown = true)
    sealed interface Data {
        val direction: SaleDirection
        val paidAt: Instant?
        val items: List<Item>?
    }

    data class Paid(override val paidAt: Instant?, override val items: List<Item>?) : Data {
        override val direction = SaleDirection.SOLD
    }

    data class PartiallyCanceled(override val paidAt: Instant?, override val items: List<Item>?) : Data {
        override val direction = SaleDirection.CANCELED
    }

    data class Canceled(override val paidAt: Instant?, override val items: List<Item>?) : Data {
        override val direction = SaleDirection.CANCELED
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Item(val productId: Long, val quantity: Long) {
        fun toSoldItem(eventId: String): SoldItem {
            if (productId < 1 || quantity !in 1..QUANTITY_MAX) {
                throw InvalidOrderSaleException("event $eventId has an item outside the accepted range")
            }
            return SoldItem(productId = productId, quantity = quantity)
        }
    }

    companion object {
        const val SUPPORTED_SCHEMA_VERSION = 1
        const val EVENT_ID_MAX_LENGTH = 36
        const val MAX_ITEMS = 500
        const val QUANTITY_MAX = 100_000L
    }
}
