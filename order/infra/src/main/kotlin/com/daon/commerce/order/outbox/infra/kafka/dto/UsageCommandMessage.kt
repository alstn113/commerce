package com.daon.commerce.order.outbox.infra.kafka.dto

import com.daon.commerce.order.common.domain.CancelFault
import com.daon.commerce.order.outbox.domain.CouponCommand
import com.daon.commerce.order.outbox.domain.CouponCommandType
import com.daon.commerce.order.outbox.domain.ReleaseReason
import com.fasterxml.jackson.annotation.JsonInclude
import java.time.Instant

data class UsageCommandMessage(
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
