package commerce.coupon.firstcome.presentation.scheduler

import commerce.coupon.firstcome.application.AdmitWaitingRoomService
import commerce.coupon.firstcome.application.RepublishFirstComeService
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@EnableScheduling
@ConditionalOnProperty("coupon.jobs-enabled", havingValue = "true")
class FirstComeJobs(
    private val republishFirstCome: RepublishFirstComeService,
    private val admitWaitingRoom: AdmitWaitingRoomService,
) {
    /** 대기열 입장: 1초마다 앞에서부터 정해진 인원(Redis가 이벤트마다 1초에 한 번만 허용해 여러 대가 돌아도 속도는 같음) */
    @Scheduled(fixedRate = 1_000) fun admit() { admitWaitingRoom() }

    /** 당첨됐는데 DB 결과가 없는 응모를 다시 큐로(소비자 멱등이라 여러 대가 돌아도 한 장) */
    @Scheduled(fixedDelay = 30_000) fun republish() { republishFirstCome() }
}
