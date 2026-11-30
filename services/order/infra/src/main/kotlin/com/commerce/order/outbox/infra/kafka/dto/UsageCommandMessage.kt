package com.commerce.order.outbox.infra.kafka.dto

import com.commerce.order.common.domain.CancelFault
import com.commerce.order.outbox.domain.CouponCommand
import com.commerce.order.outbox.domain.CouponCommandType
import com.commerce.order.outbox.domain.ReleaseReason
import com.fasterxml.jackson.annotation.JsonInclude
import java.time.Instant

data class UsageCommandMessage(
    val schemaVersion: Int = SCHEMA_VERSION,
    val commandId: Long,
    val type: CouponCommandType,
    val orderId: Long,
    val usageId: String,
    val data: Data,
) {
    @JsonInclude(JsonInclude.Include.NON_NULL)
    data class Data(
        val discountAmount: Long? = null,
        val reason: ReleaseReason? = null,
        val cancelCompletedAt: Instant? = null,
        val fault: CancelFault? = null,
    )

    companion object {
        const val SCHEMA_VERSION = 1

        fun from(
            commandId: Long,
            orderId: Long,
            usageId: String,
            command: CouponCommand,
        ): UsageCommandMessage {
            return UsageCommandMessage(
                commandId = commandId,
                type = command.type,
                orderId = orderId,
                usageId = usageId,
                data = dataOf(command),
            )
        }

        private fun dataOf(command: CouponCommand): Data {
            return when (command) {
                is CouponCommand.Confirm -> Data(discountAmount = command.discountAmount)

                is CouponCommand.Release -> Data(reason = command.reason)

                is CouponCommand.Restore -> Data(
                    cancelCompletedAt = command.cancelCompletedAt,
                    fault = command.fault,
                )
            }
        }
    }
}
