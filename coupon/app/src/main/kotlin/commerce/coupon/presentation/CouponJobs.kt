package commerce.coupon.presentation

import commerce.coupon.application.PurgeCommandLogsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@EnableScheduling
@ConditionalOnProperty("coupon.jobs-enabled", havingValue = "true")
class CouponJobs(private val purgeCommandLogs: PurgeCommandLogsService, private val republishFirstCome: commerce.coupon.application.RepublishFirstComeService) {
    /** 당첨됐는데 DB 결과가 없는 응모를 다시 큐로(소비자 멱등이라 여러 대가 돌아도 한 장) */
    @Scheduled(fixedDelay = 30_000) fun republish() { republishFirstCome() }

    @Scheduled(fixedDelay = 3_600_000) fun purge() { while (purgeCommandLogs() == PurgeCommandLogsService.BATCH) Unit }
}
