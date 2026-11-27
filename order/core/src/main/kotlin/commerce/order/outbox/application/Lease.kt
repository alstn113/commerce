package commerce.order.outbox.application

import java.time.Duration

/** 릴레이 임대 기한: 쿠폰 HTTP 읽기 타임아웃(3초)보다 충분히 길게 */
val LEASE: Duration = Duration.ofSeconds(30)
