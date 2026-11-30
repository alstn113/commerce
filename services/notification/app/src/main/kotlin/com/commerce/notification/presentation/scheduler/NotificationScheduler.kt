package com.commerce.notification.presentation.scheduler

import com.commerce.notification.application.DispatchNotificationsService
import com.commerce.notification.application.PurgeNotificationsService
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@ConditionalOnProperty("notification.jobs-enabled", havingValue = "true")
class NotificationScheduler(
    private val dispatchNotificationsService: DispatchNotificationsService,
    private val purgeNotificationsService: PurgeNotificationsService,
) {
    // 왜: 발송은 행마다 임대 토큰으로 집어 가므로 인스턴스가 여럿이어도 겹치지 않아 SchedulerLock이 없다
    @Scheduled(fixedDelay = 1000)
    fun dispatch() {
        do {
            val dispatched = dispatchNotificationsService()
        } while (dispatched == DispatchNotificationsService.BATCH_SIZE)
    }

    @Scheduled(fixedDelay = 3_600_000)
    @SchedulerLock(name = "notification-job:purge", lockAtMostFor = "PT30M", lockAtLeastFor = "PT5M")
    fun purge() {
        do {
            val purged = purgeNotificationsService()
        } while (purged > 0)
    }
}
