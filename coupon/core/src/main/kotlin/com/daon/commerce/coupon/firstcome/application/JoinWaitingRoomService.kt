package com.daon.commerce.coupon.firstcome.application

import com.daon.commerce.coupon.firstcome.application.dto.JoinWaitingRoomCommand
import com.daon.commerce.coupon.firstcome.application.dto.WaitingRoomResult
import com.daon.commerce.coupon.firstcome.application.port.WaitingRoom
import org.springframework.stereotype.Service

@Service
class JoinWaitingRoomService(
    private val waitingRoom: WaitingRoom,
    private val waitingRoomPositionHandler: WaitingRoomPositionHandler,
) {
    operator fun invoke(command: JoinWaitingRoomCommand): WaitingRoomResult {
        return waitingRoomPositionHandler.answer(templateId = command.templateId) {
            waitingRoom.join(templateId = command.templateId, userId = command.userId)
        }
    }
}
