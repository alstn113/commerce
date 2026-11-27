package commerce.coupon.firstcome.application

import commerce.coupon.common.application.exception.CouponSoldOutException
import commerce.coupon.firstcome.application.dto.WaitingRoomResult
import commerce.coupon.firstcome.application.exception.WaitingRoomNotFoundException
import commerce.coupon.firstcome.application.exception.WaitingRoomRecoveringException
import commerce.coupon.firstcome.application.exception.WaitingRoomUnavailableException
import commerce.coupon.firstcome.application.port.WaitingRoom
import commerce.coupon.firstcome.domain.WaitingRoomPolicy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

/** 줄 서기·순번 조회. 대기 중이면 순번과 다시 물어볼 간격(순번이 멀수록 길게)을 줍니다. */
@Service
class WaitingRoomService(private val room: WaitingRoom, private val policy: WaitingRoomPolicy) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** @param join true면 줄 서기, false면 순번 조회만 */
    operator fun invoke(templateId: Long, userId: Long, join: Boolean): WaitingRoomResult {
        val p = try {
            if (join) room.join(templateId, userId) else room.position(templateId, userId)
        } catch (e: Exception) {
            log.warn("waiting room unavailable: {}", e.message)
            throw WaitingRoomUnavailableException(e)
        }
        return when (p) {
            is WaitingRoom.Position.Waiting -> {
                val etaSec = p.rank / policy.admitPerSecond.coerceAtLeast(1)
                // 순번이 멀면 덜 자주 묻게: 예상 대기의 절반, 1~10초
                WaitingRoomResult.Waiting(rank = p.rank, etaSeconds = etaSec, pollAfterMs = (etaSec * 500).coerceIn(1_000, 10_000))
            }
            // 올림: 999ms 남았는데 0초로 보이지 않게. 정확한 값은 passMs
            is WaitingRoom.Position.Admitted -> WaitingRoomResult.Admitted(passSeconds = (p.remainingMs + 999) / 1000, passMs = p.remainingMs)
            WaitingRoom.Position.SoldOut -> throw CouponSoldOutException(templateId)
            WaitingRoom.Position.NoQueue -> throw WaitingRoomNotFoundException(templateId)
            WaitingRoom.Position.Recovering -> throw WaitingRoomRecoveringException(templateId) // 일부 키 유실: 줄은 그대로, 복구 뒤 다시 물으면 됨
            WaitingRoom.Position.None -> WaitingRoomResult.None
        }
    }
}
