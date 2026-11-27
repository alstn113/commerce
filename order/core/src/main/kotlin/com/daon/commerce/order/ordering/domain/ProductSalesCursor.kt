package com.daon.commerce.order.ordering.domain

import java.time.Instant
import java.time.format.DateTimeParseException
import java.util.Base64

data class ProductSalesCursor(
    val approvedAt: Instant,
    val attemptId: String,
) {
    fun encode(): String {
        val position = "$approvedAt$SEPARATOR$attemptId"
        return Base64.getUrlEncoder().withoutPadding().encodeToString(position.toByteArray(Charsets.UTF_8))
    }

    companion object {
        private const val SEPARATOR = '|'
        private const val ATTEMPT_ID_MAX_LENGTH = 64

        fun parse(text: String): ProductSalesCursor? {
            val position = decode(text) ?: return null
            val separatorIndex = position.indexOf(SEPARATOR)
            if (separatorIndex < 0) {
                return null
            }
            val attemptId = position.substring(separatorIndex + 1)
            if (attemptId.isEmpty() || attemptId.length > ATTEMPT_ID_MAX_LENGTH) {
                return null
            }
            val approvedAt = try {
                Instant.parse(position.substring(0, separatorIndex))
            } catch (exception: DateTimeParseException) {
                return null
            }
            return ProductSalesCursor(
                approvedAt = approvedAt,
                attemptId = attemptId,
            )
        }

        private fun decode(text: String): String? {
            return try {
                String(Base64.getUrlDecoder().decode(text), Charsets.UTF_8)
            } catch (exception: IllegalArgumentException) {
                null
            }
        }
    }
}
