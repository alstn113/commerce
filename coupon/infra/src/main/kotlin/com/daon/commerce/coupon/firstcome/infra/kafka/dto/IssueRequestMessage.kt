package com.daon.commerce.coupon.firstcome.infra.kafka.dto

import com.daon.commerce.coupon.firstcome.application.dto.IssueFirstComeCommand

data class IssueRequestMessage(
    val templateId: Long,
    val userId: Long,
    val requestedAt: String,
) {
    companion object {
        fun from(command: IssueFirstComeCommand): IssueRequestMessage {
            return IssueRequestMessage(
                templateId = command.templateId,
                userId = command.userId,
                requestedAt = command.requestedAt.toString(),
            )
        }
    }
}
