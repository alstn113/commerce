package commerce.coupon.application

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

/** 대기열 정책. 입장 속도는 뒤(Redis 판정·Kafka·발급 소비자)가 감당할 만큼으로 정합니다(설정). */
data class WaitingRoomPolicy(val admitPerSecond: Int, val passFor: Duration)

/** 줄 서기·순번 조회. 대기 중이면 순번과 다시 물어볼 간격(순번이 멀수록 길게)을 줍니다. */
@Service
class WaitingRoomService(private val room: WaitingRoomPort, private val policy: WaitingRoomPolicy) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** @param join true면 줄 서기, false면 순번 조회만 */
    operator fun invoke(templateId: Long, userId: Long, join: Boolean): Reply {
        val p = try {
            if (join) room.join(templateId, userId) else room.position(templateId, userId)
        } catch (e: Exception) {
            log.warn("waiting room unavailable: {}", e.message)
            return Reply.error(Reply.UNAVAILABLE, "QUEUE_UNAVAILABLE")
        }
        return when (p) {
            is WaitingRoomPort.Position.Waiting -> {
                val etaSec = p.rank / policy.admitPerSecond.coerceAtLeast(1)
                // 순번이 멀면 덜 자주 묻게: 예상 대기의 절반, 1~10초
                Reply.ok("status" to "WAITING", "rank" to p.rank, "etaSeconds" to etaSec, "pollAfterMs" to (etaSec * 500).coerceIn(1_000, 10_000))
            }
            // 올림: 999ms 남았는데 0초로 보이지 않게. 정확한 값은 passMs
            is WaitingRoomPort.Position.Admitted -> Reply.ok("status" to "ADMITTED", "passSeconds" to (p.remainingMs + 999) / 1000, "passMs" to p.remainingMs)
            WaitingRoomPort.Position.SoldOut -> Reply.error(Reply.CONFLICT, "SOLD_OUT")
            WaitingRoomPort.Position.NoQueue -> Reply.error(Reply.NOT_FOUND, "NO_WAITING_ROOM")
            WaitingRoomPort.Position.Recovering -> Reply.error(Reply.UNAVAILABLE, "QUEUE_RECOVERING") // 일부 키 유실: 줄은 그대로, 복구 뒤 다시 물으면 됨
            WaitingRoomPort.Position.None -> Reply.ok("status" to "NONE")
        }
    }
}

/** 입장 배치(1초마다, 여러 대가 돌아도 이벤트마다 1초에 한 번만 입장). */
@Service
class AdmitWaitingRoomService(private val room: WaitingRoomPort, private val templates: TemplateRepository, private val policy: WaitingRoomPolicy, private val clock: Clock) {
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
