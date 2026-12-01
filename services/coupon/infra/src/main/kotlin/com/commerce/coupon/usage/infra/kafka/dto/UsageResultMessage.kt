package com.commerce.coupon.usage.infra.kafka.dto

import com.commerce.coupon.usage.application.dto.PublishUsageResultCommand
import com.commerce.coupon.usage.application.dto.UsageOutcome
import com.commerce.coupon.usage.domain.UsageCommandType
import com.fasterxml.jackson.annotation.JsonInclude

@JsonInclude(JsonInclude.Include.NON_NULL)
data class UsageResultMessage(
    val schemaVersion: Int = SCHEMA_VERSION,
    val commandId: Long,
    val orderId: Long,
    val usageId: String,
    val type: UsageCommandType,
    val kind: UsageResultKind,
    val outcome: UsageOutcome,
    val compensationCouponId: Long?,
    val expiresAt: String?,
) {
    companion object {
        const val SCHEMA_VERSION = 1

        fun from(command: PublishUsageResultCommand): UsageResultMessage {
            val result = command.result
            return UsageResultMessage(
                commandId = command.commandId,
                orderId = command.orderId,
                usageId = command.usageId,
                type = command.type,
                kind = UsageResultKind.from(result.outcome),
                outcome = result.outcome,
                compensationCouponId = result.compensationCouponId,
                expiresAt = result.expiresAt?.toString(),
            )
        }
    }
}
