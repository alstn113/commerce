package com.commerce.order.checkout.application

import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

@Service
class PurgeExpiredCheckoutsService(private val checkoutRepository: CheckoutRepository, private val clock: Clock) {
    operator fun invoke(): Int {
        return checkoutRepository.purgeExpired(before = clock.instant().minus(RETENTION), limit = BATCH_SIZE)
    }

    companion object {
        const val BATCH_SIZE = 1000
        val RETENTION: Duration = Duration.ofDays(1)
    }
}
