package com.daon.commerce.order.product.application

import com.daon.commerce.order.product.application.port.ProductEventRepository
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

@Service
class PurgeProductEventsService(
    private val productEventRepository: ProductEventRepository,
    private val clock: Clock,
) {
    operator fun invoke(): Int {
        return productEventRepository.purgePublished(clock.instant().minus(RETENTION))
    }

    companion object {
        const val BATCH_SIZE = 1000
        val RETENTION: Duration = Duration.ofDays(7)
    }
}
