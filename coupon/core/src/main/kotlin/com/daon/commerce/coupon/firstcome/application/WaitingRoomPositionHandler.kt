package com.daon.commerce.coupon.firstcome.application

import com.daon.commerce.coupon.common.application.exception.CouponSoldOutException
import com.daon.commerce.coupon.firstcome.application.dto.WaitingRoomResult
import com.daon.commerce.coupon.firstcome.application.exception.WaitingRoomNotFoundException
import com.daon.commerce.coupon.firstcome.application.exception.WaitingRoomRecoveringException
import com.daon.commerce.coupon.firstcome.application.exception.WaitingRoomUnavailableException
import com.daon.commerce.coupon.firstcome.application.port.WaitingRoomPort
import com.daon.commerce.coupon.firstcome.domain.WaitingRoomPolicy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

@Component
class WaitingRoomPositionHandler(private val waitingRoomPolicy: WaitingRoomPolicy) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun answer(
        templateId: Long,
        readPosition: () -> WaitingRoomPort.Position,
    ): WaitingRoomResult {
        val position =
            try {
                readPosition()
            } catch (exception: Exception) {
                log.warn("waiting room unavailable: {}", exception.message)
                throw WaitingRoomUnavailableException(exception)
            }
        return toResult(templateId = templateId, position = position)
    }

    private fun toResult(
        templateId: Long,
        position: WaitingRoomPort.Position,
    ): WaitingRoomResult {
        return when (position) {
            is WaitingRoomPort.Position.Waiting -> {
                val etaSeconds = waitingRoomPolicy.etaSeconds(position.rank)
                WaitingRoomResult.Waiting(
                    rank = position.rank,
                    etaSeconds = etaSeconds,
                    pollAfterMillis = waitingRoomPolicy.pollAfterMillis(etaSeconds),
                )
            }

            is WaitingRoomPort.Position.Admitted -> {
                WaitingRoomResult.Admitted(
                    passSeconds = waitingRoomPolicy.passSeconds(position.remainingMillis),
                    passMillis = position.remainingMillis,
                )
            }

            WaitingRoomPort.Position.SoldOut -> {
                throw CouponSoldOutException(templateId)
            }

            WaitingRoomPort.Position.NoQueue -> {
                throw WaitingRoomNotFoundException(templateId)
            }

            WaitingRoomPort.Position.Recovering -> {
                throw WaitingRoomRecoveringException(templateId)
            }

            WaitingRoomPort.Position.None -> {
                WaitingRoomResult.None
            }
        }
    }
}
