package commerce.coupon.firstcome.domain

import java.time.Duration

/** 대기열 정책. 입장 속도는 뒤(Redis 판정·Kafka·발급 소비자)가 감당할 만큼으로 정합니다(설정). */
data class WaitingRoomPolicy(val admitPerSecond: Int, val passFor: Duration)
