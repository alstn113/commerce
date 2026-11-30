package com.daon.commerce.notification.presentation.scheduler

import com.daon.commerce.notification.application.DispatchNotificationsService
import com.daon.commerce.notification.application.PurgeNotificationsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@EnableScheduling
@ConditionalOnProperty("notification.jobs-enabled", havingValue = "true")
class NotificationScheduler(
    private val dispatchNotificationsService: DispatchNotificationsService,
    private val purgeNotificationsService: PurgeNotificationsService,
) {
    @Scheduled(fixedDelay = 1000)
    fun dispatch() {
        do {
            val dispatched = dispatchNotificationsService()
        } while (dispatched == DispatchNotificationsService.BATCH_SIZE)
    }

    @Scheduled(fixedDelay = 3_600_000)
    fun purge() {
        do {
            val purged = purgeNotificationsService()
        } while (purged > 0)
    }
}
