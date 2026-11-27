package com.daon.commerce.coupon.firstcome.presentation.api.dto

import com.daon.commerce.coupon.firstcome.application.dto.WaitingRoomResult
import com.fasterxml.jackson.annotation.JsonInclude

@JsonInclude(JsonInclude.Include.NON_NULL)
data class WaitingRoomResponse(
    val status: String,
    val rank: Long? = null,
    val etaSeconds: Long? = null,
    val pollAfterMs: Long? = null,
    val passSeconds: Long? = null,
    val passMs: Long? = null,
) {
    companion object {
        fun from(result: WaitingRoomResult): WaitingRoomResponse {
            return when (result) {
                is WaitingRoomResult.Waiting -> {
                    WaitingRoomResponse(
                        status = "WAITING",
                        rank = result.rank,
                        etaSeconds = result.etaSeconds,
                        pollAfterMs = result.pollAfterMillis,
                    )
                }

                is WaitingRoomResult.Admitted -> {
                    WaitingRoomResponse(
                        status = "ADMITTED",
                        passSeconds = result.passSeconds,
                        passMs = result.passMillis,
                    )
                }

                WaitingRoomResult.None -> {
                    WaitingRoomResponse(status = "NONE")
                }
            }
        }
    }
}
