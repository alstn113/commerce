package commerce.coupon.firstcome.application.dto

data class JoinWaitingRoomCommand(
    val templateId: Long,
    val userId: Long,
)
