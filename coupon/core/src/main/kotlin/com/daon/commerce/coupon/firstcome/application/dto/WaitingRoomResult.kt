package com.daon.commerce.coupon.firstcome.application.dto

sealed interface WaitingRoomResult {
    data class Waiting(
        val rank: Long,
        val etaSeconds: Long,
        val pollAfterMillis: Long,
    ) : WaitingRoomResult

    data class Admitted(
        val passSeconds: Long,
        val passMillis: Long,
    ) : WaitingRoomResult

    data object None : WaitingRoomResult
}
