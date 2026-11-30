package com.daon.commerce.notification.presentation.consumer.dto

import com.daon.commerce.notification.application.dto.ReceiveOrderEventCommand
import com.daon.commerce.notification.application.exception.InvalidOrderEventMessageException
import com.daon.commerce.notification.domain.OrderEventDetail
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo
import java.time.Instant

data class OrderEventMessage(
    val eventId: String,
    val type: String,
    val orderId: Long,
    val userId: Long,
    val occurredAt: Instant,
    @JsonTypeInfo(
        use = JsonTypeInfo.Id.NAME,
        include = JsonTypeInfo.As.EXTERNAL_PROPERTY,
        property = "type",
        visible = true,
        defaultImpl = Void::class,
    )
    val data: Data?,
) {
    fun toCommand(): ReceiveOrderEventCommand {
        if (eventId.length > EVENT_ID_MAX_LENGTH) {
            throw InvalidOrderEventMessageException("event id longer than $EVENT_ID_MAX_LENGTH")
        }
        if (type.length > TYPE_MAX_LENGTH) {
            throw InvalidOrderEventMessageException("event $eventId type longer than $TYPE_MAX_LENGTH")
        }
        return ReceiveOrderEventCommand(
            eventId = eventId,
            type = type,
            orderId = orderId,
            userId = userId,
            occurredAt = occurredAt,
            detail = data?.toDetail(),
        )
    }

    @JsonSubTypes(
        JsonSubTypes.Type(value = Paid::class, name = "ORDER_PAID"),
        JsonSubTypes.Type(value = PaymentFailed::class, name = "PAYMENT_FAILED"),
        JsonSubTypes.Type(value = PartiallyCanceled::class, name = "ORDER_PARTIALLY_CANCELED"),
        JsonSubTypes.Type(value = Canceled::class, name = "ORDER_CANCELED"),
        JsonSubTypes.Type(value = Expired::class, name = "ORDER_EXPIRED"),
        JsonSubTypes.Type(value = CouponCompensated::class, name = "COUPON_COMPENSATED"),
    )
    @JsonIgnoreProperties(ignoreUnknown = true)
    sealed interface Data {
        fun toDetail(): OrderEventDetail
    }

    data class Paid(val paidAmount: Long) : Data {
        override fun toDetail(): OrderEventDetail {
            return OrderEventDetail.Paid(paidAmount)
        }
    }

    class PaymentFailed : Data {
        override fun toDetail(): OrderEventDetail {
            return OrderEventDetail.PaymentFailed
        }
    }

    data class PartiallyCanceled(val refundAmount: Long) : Data {
        override fun toDetail(): OrderEventDetail {
            return OrderEventDetail.PartiallyCanceled(refundAmount)
        }
    }

    data class Canceled(val refundAmount: Long) : Data {
        override fun toDetail(): OrderEventDetail {
            return OrderEventDetail.Canceled(refundAmount)
        }
    }

    class Expired : Data {
        override fun toDetail(): OrderEventDetail {
            return OrderEventDetail.Expired
        }
    }

    data class CouponCompensated(val expiresAt: Instant) : Data {
        override fun toDetail(): OrderEventDetail {
            return OrderEventDetail.CouponCompensated(expiresAt)
        }
    }

    companion object {
        const val EVENT_ID_MAX_LENGTH = 36
        const val TYPE_MAX_LENGTH = 40
    }
}
