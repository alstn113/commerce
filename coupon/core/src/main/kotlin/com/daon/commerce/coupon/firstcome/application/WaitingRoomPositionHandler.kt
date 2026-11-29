package com.daon.commerce.coupon.firstcome.application

import com.daon.commerce.coupon.common.application.exception.CouponSoldOutException
import com.daon.commerce.coupon.firstcome.application.dto.WaitingRoomResult
import com.daon.commerce.coupon.firstcome.application.exception.WaitingRoomNotFoundException
import com.daon.commerce.coupon.firstcome.application.exception.WaitingRoomRecoveringException
import com.daon.commerce.coupon.firstcome.application.exception.WaitingRoomUnavailableException
import com.daon.commerce.coupon.firstcome.domain.WaitingRoomPolicy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

@Component
class WaitingRoomPositionHandler(private val waitingRoomPolicy: WaitingRoomPolicy) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun answer(templateId: Long, readPosition: () -> WaitingRoomQueue.Position): WaitingRoomResult {
        val position =
            try {
                readPosition()
            } catch (exception: Exception) {
                log.warn("waiting room unavailable: {}", exception.message)
                throw WaitingRoomUnavailableException(exception)
            }
        return toResult(templateId = templateId, position = position)
    }

    private fun toResult(templateId: Long, position: WaitingRoomQueue.Position): WaitingRoomResult {
        return when (position) {
            is WaitingRoomQueue.Position.Waiting -> {
                val etaSeconds = waitingRoomPolicy.etaSeconds(position.rank)
                WaitingRoomResult.Waiting(
                    rank = position.rank,
                    etaSeconds = etaSeconds,
                    pollAfterMillis = waitingRoomPolicy.pollAfterMillis(etaSeconds),
                )
            }

            is WaitingRoomQueue.Position.Admitted -> {
                WaitingRoomResult.Admitted(
                    passSeconds = waitingRoomPolicy.passSeconds(position.remainingMillis),
                    passMillis = position.remainingMillis,
                )
            }

            WaitingRoomQueue.Position.SoldOut -> {
                throw CouponSoldOutException(templateId)
            }

            WaitingRoomQueue.Position.NoQueue -> {
                throw WaitingRoomNotFoundException(templateId)
            }

            WaitingRoomQueue.Position.Recovering -> {
                throw WaitingRoomRecoveringException(templateId)
            }

            WaitingRoomQueue.Position.None -> {
                WaitingRoomResult.None
            }
        }
    }
}
