package com.commerce.coupon.firstcome.infra.kafka.dto

import com.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand

data class IssueRequestMessage(
    val schemaVersion: Int = SCHEMA_VERSION,
    val templateId: Long,
    val userId: Long,
    val requestedAt: String,
) {
    companion object {
        const val SCHEMA_VERSION = 1

        fun from(command: IssueFirstComeCommand): IssueRequestMessage {
            return IssueRequestMessage(
                templateId = command.templateId,
                userId = command.userId,
                requestedAt = command.requestedAt.toString(),
            )
        }
    }
}
