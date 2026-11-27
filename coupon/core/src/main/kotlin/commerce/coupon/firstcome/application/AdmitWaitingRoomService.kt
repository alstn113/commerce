package commerce.coupon.firstcome.application

import commerce.coupon.common.application.port.TemplateRepository
import commerce.coupon.firstcome.application.port.WaitingRoom
import commerce.coupon.firstcome.domain.WaitingRoomPolicy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock

/** 입장 배치(1초마다, 여러 대가 돌아도 이벤트마다 1초에 한 번만 입장). */
@Service
class AdmitWaitingRoomService(private val room: WaitingRoom, private val templates: TemplateRepository, private val policy: WaitingRoomPolicy, private val clock: Clock) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** @return 이번에 입장시킨 수 */
    operator fun invoke(): Int {
        val now = clock.instant()
        return templates.openFirstComeEvents(now).filter { it.waitingRoom }.sumOf { e ->
            runCatching { room.admit(e.templateId, policy.admitPerSecond, policy.passFor) }
                .onFailure { log.warn("admit {} failed: {}", e.templateId, it.message) }.getOrDefault(0)
        }
    }
}
