package com.daon.commerce.order.outbox.application

import com.daon.commerce.order.outbox.application.port.OrderEventRepository
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

@Service
class PurgeOrderEventsService(
    private val orderEventRepository: OrderEventRepository,
    private val clock: Clock,
) {
    operator fun invoke(): Int {
        return orderEventRepository.purgePublished(before = clock.instant().minus(RETENTION), limit = BATCH_SIZE)
    }

    companion object {
        const val BATCH_SIZE = 1000
        val RETENTION: Duration = Duration.ofDays(7)
    }
}
