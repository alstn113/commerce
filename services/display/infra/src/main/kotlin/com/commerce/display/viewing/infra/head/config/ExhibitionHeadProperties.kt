package com.commerce.display.viewing.infra.head.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("display.head")
data class ExhibitionHeadProperties(
    val refreshAfter: Duration = Duration.ofMillis(1_500),
    val expireAfter: Duration = Duration.ofMillis(2_500),
    val lease: Duration = Duration.ofSeconds(10),
    val readDeadline: Duration = Duration.ofMillis(300),
    val knownReadConcurrency: Int = 6,
    val unknownReadConcurrency: Int = 2,
    val maxEntries: Long = 10_000,
) {
    init {
        require(refreshAfter < expireAfter) { "display.head.refresh-after는 expire-after보다 짧아야 합니다" }
        require(expireAfter < lease) { "display.head.expire-after는 lease보다 짧아야 합니다" }
        require(lease.toMillis() >= 1) { "display.head.lease는 1밀리초 이상이어야 합니다" }
        require(readDeadline.toMillis() >= 1) { "display.head.read-deadline은 1밀리초 이상이어야 합니다" }
        require(knownReadConcurrency >= 1 && unknownReadConcurrency >= 1) {
            "display.head의 읽기 동시 수는 1 이상이어야 합니다"
        }
        require(maxEntries >= 1) { "display.head.max-entries는 1 이상이어야 합니다" }
    }
}
