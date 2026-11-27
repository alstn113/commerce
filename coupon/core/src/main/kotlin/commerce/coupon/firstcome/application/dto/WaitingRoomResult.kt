package commerce.coupon.firstcome.application.dto

sealed interface WaitingRoomResult {
    data class Waiting(val rank: Long, val etaSeconds: Long, val pollAfterMs: Long) : WaitingRoomResult
    data class Admitted(val passSeconds: Long, val passMs: Long) : WaitingRoomResult
    data object None : WaitingRoomResult
}
