package com.daon.commerce.coupon.firstcome.application.port

import java.time.Duration

interface WaitingRoomPort {
    sealed interface Position {
        data class Waiting(val rank: Long) : Position

        data class Admitted(val remainingMillis: Long) : Position

        data object SoldOut : Position

        data object None : Position

        data object NoQueue : Position

        data object Recovering : Position
    }

    fun join(
        templateId: Long,
        userId: Long,
    ): Position

    fun position(
        templateId: Long,
        userId: Long,
    ): Position

    fun admit(
        templateId: Long,
        maxAdmitCount: Int,
        passFor: Duration,
    ): Int
}
