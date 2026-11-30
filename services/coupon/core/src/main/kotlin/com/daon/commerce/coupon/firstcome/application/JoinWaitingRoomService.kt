package com.daon.commerce.coupon.firstcome.application

import com.daon.commerce.coupon.firstcome.application.dto.JoinWaitingRoomCommand
import com.daon.commerce.coupon.firstcome.application.dto.WaitingRoomResult
import org.springframework.stereotype.Service

@Service
class JoinWaitingRoomService(
    private val waitingRoomQueue: WaitingRoomQueue,
    private val waitingRoomPositionHandler: WaitingRoomPositionHandler,
) {
    operator fun invoke(command: JoinWaitingRoomCommand): WaitingRoomResult {
        return waitingRoomPositionHandler.answer(templateId = command.templateId) {
            waitingRoomQueue.join(templateId = command.templateId, userId = command.userId)
        }
    }
}
