package com.commerce.order.payment.presentation.consumer.dto

import com.commerce.order.outbox.domain.CouponCommandReference
import com.commerce.order.outbox.domain.CouponCommandType
import com.commerce.order.outbox.domain.CouponReply
import com.commerce.order.outbox.domain.RejectKind
import com.commerce.order.outbox.domain.RestoreResult
import com.commerce.order.payment.application.dto.ReceiveCouponReplyCommand
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.time.Instant

@JsonIgnoreProperties(ignoreUnknown = true)
data class UsageResultMessage(
    val schemaVersion: Int,
    val commandId: Long,
    val orderId: Long,
    val usageId: String,
    val type: CouponCommandType,
    val kind: UsageResultKind,
    val outcome: String,
    val compensationCouponId: Long? = null,
    val expiresAt: String? = null,
) {
    init {
        require(schemaVersion == SUPPORTED_SCHEMA_VERSION) {
            "usage result schemaVersion $schemaVersion is not supported"
        }
    }

    fun toCommand(): ReceiveCouponReplyCommand {
        return ReceiveCouponReplyCommand(
            reference = CouponCommandReference(
                commandId = commandId,
                orderId = orderId,
                usageId = usageId,
                type = type,
            ),
            reply = toReply(),
        )
    }

    private fun toReply(): CouponReply {
        return when (kind) {
            UsageResultKind.DONE -> done()
            UsageResultKind.RETRY -> CouponReply.RetryLater("$kind $outcome")
            UsageResultKind.BAD_REQUEST -> rejected(RejectKind.BAD_REQUEST)
            UsageResultKind.NOT_FOUND -> rejected(RejectKind.NOT_FOUND)
            UsageResultKind.CONFLICT -> rejected(RejectKind.CONFLICT)
            UsageResultKind.UNPROCESSABLE -> rejected(RejectKind.UNPROCESSABLE)
        }
    }

    private fun done(): CouponReply.Done {
        if (type == CouponCommandType.RESTORE && RestoreResult.valueOf(outcome) == RestoreResult.COMPENSATED) {
            requireNotNull(compensationCouponId) { "compensated result of command $commandId has no coupon id" }
            Instant.parse(requireNotNull(expiresAt) { "compensated result of command $commandId has no expiry" })
        }
        return CouponReply.Done(
            result = outcome,
            compensationCouponId = compensationCouponId,
            expiresAt = expiresAt,
        )
    }

    private fun rejected(rejectKind: RejectKind): CouponReply.Rejected {
        return CouponReply.Rejected(
            kind = rejectKind,
            reason = outcome,
            detail = kind.name,
        )
    }

    companion object {
        const val SUPPORTED_SCHEMA_VERSION = 1
    }
}
