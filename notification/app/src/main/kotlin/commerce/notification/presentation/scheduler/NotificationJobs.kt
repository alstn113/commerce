package commerce.notification.presentation.scheduler

import commerce.notification.application.DispatchNotificationsService
import commerce.notification.application.PurgeNotificationsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@EnableScheduling
@ConditionalOnProperty("notification.jobs-enabled", havingValue = "true")
class NotificationJobs(private val dispatchNotifications: DispatchNotificationsService, private val purgeNotifications: PurgeNotificationsService) {
    @Scheduled(fixedDelay = 1000) fun dispatch() { while (dispatchNotifications() == 50) Unit }
    @Scheduled(fixedDelay = 3_600_000) fun purge() { while (purgeNotifications() > 0) Unit }
}
