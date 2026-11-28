package com.daon.commerce.display.viewing.presentation.scheduler

import com.daon.commerce.display.viewing.application.PrimeUpcomingExhibitionsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@EnableScheduling
@ConditionalOnProperty("display.jobs-enabled", havingValue = "true", matchIfMissing = true)
class PrimeUpcomingExhibitionsScheduler(private val primeUpcomingExhibitionsService: PrimeUpcomingExhibitionsService) {
    @Scheduled(fixedDelay = PRIME_INTERVAL_MILLIS)
    fun prime() {
        primeUpcomingExhibitionsService()
    }

    companion object {
        private const val PRIME_INTERVAL_MILLIS = 10_000L
    }
}
