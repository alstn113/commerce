package commerce.coupon.presentation.scheduler

import commerce.coupon.application.PurgeCommandLogsService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@EnableScheduling
@ConditionalOnProperty("coupon.jobs-enabled", havingValue = "true")
class CouponJobs(
    private val purgeCommandLogs: PurgeCommandLogsService,
    private val republishFirstCome: commerce.coupon.application.RepublishFirstComeService,
    private val admitWaitingRoom: commerce.coupon.application.AdmitWaitingRoomService,
) {
    /** 대기열 입장: 1초마다 앞에서부터 정해진 인원(Redis가 이벤트마다 1초에 한 번만 허용해 여러 대가 돌아도 속도는 같음) */
    @Scheduled(fixedRate = 1_000) fun admit() { admitWaitingRoom() }

    /** 당첨됐는데 DB 결과가 없는 응모를 다시 큐로(소비자 멱등이라 여러 대가 돌아도 한 장) */
    @Scheduled(fixedDelay = 30_000) fun republish() { republishFirstCome() }

    @Scheduled(fixedDelay = 3_600_000) fun purge() { while (purgeCommandLogs() == PurgeCommandLogsService.BATCH) Unit }
}
