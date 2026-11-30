package com.daon.commerce.coupon.firstcome.application

import com.daon.commerce.coupon.firstcome.application.dto.WaitingRoomPositionQuery
import com.daon.commerce.coupon.firstcome.application.dto.WaitingRoomResult
import org.springframework.stereotype.Service

@Service
class GetWaitingRoomPositionService(
    private val waitingRoomQueue: WaitingRoomQueue,
    private val waitingRoomPositionHandler: WaitingRoomPositionHandler,
) {
    operator fun invoke(query: WaitingRoomPositionQuery): WaitingRoomResult {
        return waitingRoomPositionHandler.answer(templateId = query.templateId) {
            waitingRoomQueue.position(templateId = query.templateId, userId = query.userId)
        }
    }
}
