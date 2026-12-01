package com.commerce.display.viewing.presentation.scheduler

import com.commerce.display.viewing.application.PrimeUpcomingExhibitionsService
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
class PrimeUpcomingExhibitionsScheduler(private val primeUpcomingExhibitionsService: PrimeUpcomingExhibitionsService) {
    @Scheduled(fixedDelay = PRIME_INTERVAL_MILLIS)
    fun prime() {
        primeUpcomingExhibitionsService()
    }

    companion object {
        private const val PRIME_INTERVAL_MILLIS = 10_000L
    }
}
