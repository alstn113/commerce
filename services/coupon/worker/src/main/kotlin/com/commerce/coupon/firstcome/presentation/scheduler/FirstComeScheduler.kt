package com.commerce.coupon.firstcome.presentation.scheduler

import com.commerce.coupon.firstcome.application.RepublishFirstComeService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
class FirstComeScheduler(private val republishFirstComeService: RepublishFirstComeService) {
    @Scheduled(fixedDelay = 30_000)
    @SchedulerLock(name = "coupon-job:republish", lockAtMostFor = "PT1M", lockAtLeastFor = "PT20S")
    fun republish() {
        republishFirstComeService()
    }
}
