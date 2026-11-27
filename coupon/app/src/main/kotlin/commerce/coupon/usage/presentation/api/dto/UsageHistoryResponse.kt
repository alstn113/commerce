package commerce.coupon.usage.presentation.api.dto

import commerce.coupon.usage.application.dto.UsageHistoryView

data class UsageHistoryResponse(val usageId: String, val status: String, val discountAmount: Long?, val commands: List<CommandRecordResponse>) {
    companion object {
        fun from(view: UsageHistoryView) = UsageHistoryResponse(
            usageId = view.usageId,
            status = view.status.name,
            discountAmount = view.discountAmount,
            commands = view.commands.map { CommandRecordResponse(it.seq, it.command, it.responseStatus) },
        )
    }
}
