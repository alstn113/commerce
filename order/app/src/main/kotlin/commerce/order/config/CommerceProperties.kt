package commerce.order.config

import org.springframework.boot.context.properties.ConfigurationProperties
import java.time.Duration

@ConfigurationProperties("commerce")
data class CommerceProperties(
    val couponBaseUrl: String,
    val payLimit: Duration,
    val reconcileAfter: Duration,
    val manualReviewAfter: Duration,
    val jobsEnabled: Boolean,
    val fakePgLatency: Duration = Duration.ZERO,
    val relayWorkers: Int = 1,
)
