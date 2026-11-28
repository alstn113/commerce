package com.daon.commerce.order.outbox.application

import com.daon.commerce.order.outbox.application.port.CouponOutboxRepository
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

@Service
class PurgeCouponCommandsService(private val couponOutboxRepository: CouponOutboxRepository, private val clock: Clock) {
    operator fun invoke(): Int {
        return couponOutboxRepository.purgeClosed(before = clock.instant().minus(RETENTION), limit = BATCH_SIZE)
    }

    companion object {
        const val BATCH_SIZE = 1000
        val RETENTION: Duration = Duration.ofDays(30)
    }
}
