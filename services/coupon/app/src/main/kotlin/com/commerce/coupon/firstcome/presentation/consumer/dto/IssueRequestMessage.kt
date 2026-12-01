package com.commerce.coupon.firstcome.presentation.consumer.dto

import com.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.time.Instant

@JsonIgnoreProperties(ignoreUnknown = true)
data class IssueRequestMessage(
    val schemaVersion: Int,
    val templateId: Long,
    val userId: Long,
    val requestedAt: Instant,
) {
    init {
        require(schemaVersion == SUPPORTED_SCHEMA_VERSION) {
            "issue request schemaVersion $schemaVersion is not supported"
        }
    }

    fun toCommand(): IssueFirstComeCommand {
        return IssueFirstComeCommand(templateId = templateId, userId = userId, requestedAt = requestedAt)
    }

    companion object {
        const val SUPPORTED_SCHEMA_VERSION = 1
    }
}
