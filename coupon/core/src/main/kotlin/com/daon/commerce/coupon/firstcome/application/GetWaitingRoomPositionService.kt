package com.daon.commerce.coupon.firstcome.application

import com.daon.commerce.coupon.firstcome.application.dto.WaitingRoomPositionQuery
import com.daon.commerce.coupon.firstcome.application.dto.WaitingRoomResult
import com.daon.commerce.coupon.firstcome.application.port.WaitingRoom
import org.springframework.stereotype.Service

@Service
class GetWaitingRoomPositionService(
    private val waitingRoom: WaitingRoom,
    private val waitingRoomPositionHandler: WaitingRoomPositionHandler,
) {
    operator fun invoke(query: WaitingRoomPositionQuery): WaitingRoomResult {
        return waitingRoomPositionHandler.answer(templateId = query.templateId) {
            waitingRoom.position(templateId = query.templateId, userId = query.userId)
        }
    }
}
