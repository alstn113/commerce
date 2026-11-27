package commerce.coupon.infra.kafka.dto

import commerce.coupon.application.dto.IssueFirstComeCommand

data class IssueRequestMessage(val templateId: Long, val userId: Long, val requestedAt: String) {
    companion object {
        fun from(command: IssueFirstComeCommand) = IssueRequestMessage(command.templateId, command.userId, command.requestedAt.toString())
    }
}
