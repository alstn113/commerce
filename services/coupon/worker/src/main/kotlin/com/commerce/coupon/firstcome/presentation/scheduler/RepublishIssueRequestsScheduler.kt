package com.commerce.coupon.firstcome.presentation.scheduler

import com.commerce.coupon.firstcome.application.RepublishIssueRequestsService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Duration

@Component
class RepublishIssueRequestsScheduler(
    private val republishIssueRequestsService: RepublishIssueRequestsService,
    @param:Value("\${coupon.first-come.republish-grace:PT10S}") private val grace: Duration,
) {
    @Scheduled(fixedDelayString = "\${coupon.first-come.republish-delay:PT5S}")
    @SchedulerLock(name = "coupon-job:republish-issue-requests", lockAtMostFor = "PT1M", lockAtLeastFor = "PT5S")
    fun republish() {
        republishIssueRequestsService(grace)
    }
}
