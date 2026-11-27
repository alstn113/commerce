package com.daon.commerce.coupon.usage.presentation.api.dto

import com.daon.commerce.coupon.usage.application.dto.UsageHistoryResult

data class UsageHistoryResponse(
    val usageId: String,
    val status: String,
    val discountAmount: Long?,
    val commands: List<CommandLogRecordResponse>,
) {
    companion object {
        fun from(result: UsageHistoryResult): UsageHistoryResponse {
            return UsageHistoryResponse(
                usageId = result.usageId,
                status = result.status.name,
                discountAmount = result.discountAmount,
                commands =
                result.commands.map { record ->
                    CommandLogRecordResponse(
                        sequence = record.sequence,
                        command = record.command,
                        status = record.responseStatus,
                    )
                },
            )
        }
    }
}
