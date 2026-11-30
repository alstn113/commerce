package com.commerce.coupon.firstcome.presentation.scheduler

import com.commerce.coupon.config.WorkerOnly
import com.commerce.coupon.firstcome.application.AdmitWaitingRoomService
import com.commerce.coupon.firstcome.application.RepublishFirstComeService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
@ConditionalOnProperty("coupon.jobs-enabled", havingValue = "true")
class FirstComeScheduler(
    private val republishFirstComeService: RepublishFirstComeService,
    private val admitWaitingRoomService: AdmitWaitingRoomService,
) {
    // 왜: 최소 보유를 주기보다 조금 짧게 둬 worker마다 어긋난 타이머가 같은 초에 입장을 두 번 시키지 않게 함(입장 속도 = admit-per-second)
    @Scheduled(fixedRate = 1_000)
    @SchedulerLock(name = "coupon-job:admit", lockAtMostFor = "PT30S", lockAtLeastFor = "PT0.9S")
    fun admit() {
        admitWaitingRoomService()
    }

    @Scheduled(fixedDelay = 30_000)
    @SchedulerLock(name = "coupon-job:republish", lockAtMostFor = "PT1M", lockAtLeastFor = "PT20S")
    fun republish() {
        republishFirstComeService()
    }
}
