package commerce.order.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("commerce")
data class CommerceProps(
    val couponBaseUrl: String,
    val payLimit: Duration,
    val reconcileAfter: Duration,
    val manualReviewAfter: Duration,
    val jobsEnabled: Boolean,
    val fakePgLatency: Duration = Duration.ZERO,
    /** outbox 릴레이 동시 작업자 수. SKIP LOCKED라 늘려도 같은 행을 두 번 보내지 않습니다. */
    val relayWorkers: Int = 1,
)
