package commerce.coupon.firstcome.domain

import java.time.Duration

/** 대기열 정책. 입장 속도는 뒤(Redis 판정·Kafka·발급 소비자)가 감당할 만큼으로 정합니다(설정). */
data class WaitingRoomPolicy(val admitPerSecond: Int, val passFor: Duration) {
    fun etaSeconds(rank: Long): Long = rank / admitPerSecond.coerceAtLeast(1)

    fun pollAfterMs(etaSeconds: Long): Long = (etaSeconds * POLL_FRACTION_MS).coerceIn(MIN_POLL_MS, MAX_POLL_MS)

    fun passSeconds(remainingMs: Long): Long = (remainingMs + MILLIS_PER_SECOND - 1) / MILLIS_PER_SECOND

    companion object {
        private const val POLL_FRACTION_MS = 500L
        private const val MIN_POLL_MS = 1_000L
        private const val MAX_POLL_MS = 10_000L
        private const val MILLIS_PER_SECOND = 1_000L
    }
}
