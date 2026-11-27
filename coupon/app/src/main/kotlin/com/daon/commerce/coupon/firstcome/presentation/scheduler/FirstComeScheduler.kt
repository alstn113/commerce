package com.daon.commerce.coupon.firstcome.presentation.scheduler

import com.daon.commerce.coupon.config.WorkerOnly
import com.daon.commerce.coupon.firstcome.application.AdmitWaitingRoomService
import com.daon.commerce.coupon.firstcome.application.RepublishFirstComeService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@EnableScheduling
@ConditionalOnProperty("coupon.jobs-enabled", havingValue = "true")
class FirstComeScheduler(
    private val republishFirstComeService: RepublishFirstComeService,
    private val admitWaitingRoomService: AdmitWaitingRoomService,
) {
    @Scheduled(fixedRate = 1_000)
    fun admit() {
        admitWaitingRoomService()
    }

    @Scheduled(fixedDelay = 30_000)
    fun republish() {
        republishFirstComeService()
    }
}
