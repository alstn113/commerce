package com.daon.commerce.order.outbox.infra.coupon.dto

import com.daon.commerce.order.common.domain.CancelFault
import com.daon.commerce.order.outbox.domain.CouponCommand
import com.daon.commerce.order.outbox.domain.ReleaseReason
import com.fasterxml.jackson.annotation.JsonProperty
import java.time.Instant

sealed class CouponUsageRequest {
    abstract fun toCommand(): CouponCommand

    data class Confirm(
        val discountAmount: Long,
        @JsonProperty("seq")
        val sequence: Int,
    ) : CouponUsageRequest() {
        override fun toCommand(): CouponCommand {
            return CouponCommand.Confirm(discountAmount)
        }
    }

    data class Release(
        val reason: ReleaseReason,
        @JsonProperty("seq")
        val sequence: Int,
    ) : CouponUsageRequest() {
        override fun toCommand(): CouponCommand {
            return CouponCommand.Release(reason)
        }
    }

    data class Restore(
        val cancelCompletedAt: Instant,
        val fault: CancelFault,
        @JsonProperty("seq")
        val sequence: Int,
    ) : CouponUsageRequest() {
        override fun toCommand(): CouponCommand {
            return CouponCommand.Restore(
                cancelCompletedAt = cancelCompletedAt,
                fault = fault,
            )
        }
    }

    companion object {
        fun from(command: CouponCommand): CouponUsageRequest {
            return when (command) {
                is CouponCommand.Confirm -> Confirm(
                    discountAmount = command.discountAmount,
                    sequence = command.sequence,
                )

                is CouponCommand.Release -> Release(
                    reason = command.reason,
                    sequence = command.sequence,
                )

                is CouponCommand.Restore -> Restore(
                    cancelCompletedAt = command.cancelCompletedAt,
                    fault = command.fault,
                    sequence = command.sequence,
                )
            }
        }

        fun typeOf(commandName: String): Class<out CouponUsageRequest> {
            return when (commandName) {
                CONFIRM -> Confirm::class.java
                RELEASE -> Release::class.java
                RESTORE -> Restore::class.java
                else -> error("unknown coupon command $commandName")
            }
        }

        private const val CONFIRM = "confirm"
        private const val RELEASE = "release"
        private const val RESTORE = "restore"
    }
}
