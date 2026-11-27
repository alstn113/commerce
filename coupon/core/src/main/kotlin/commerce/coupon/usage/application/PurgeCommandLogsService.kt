package commerce.coupon.usage.application

import commerce.coupon.usage.application.port.CommandLogRepository
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

/**
 * 끝난 사용 건의 명령 기록 정리. 기록은 "같은 명령을 다시 보내면 같은 답"을 위한 것이라, 주문 서비스가 다시 보낼 일이 없어진 뒤에는 필요 없습니다.
 * 30일 뒤에도 늦은 재전송이 오면 기록 없이 규칙으로 판정합니다(끝난 사용 건이라 409). 사용 건 행(묘비 포함)은 지우지 않습니다.
 * 계약(51)이 말하는 "같은 요청이면 같은 응답"은 30일까지입니다. 그 뒤 재전송(예: 주문 DB를 백업에서 되살려 outbox를 다시 보냄)은
 * 저장된 200·보상 쿠폰 ID 대신 409를 받고, 주문 쪽은 이를 거절로 보고 경보·사람 확인으로 넘깁니다.
 */
@Service
class PurgeCommandLogsService(private val log: CommandLogRepository, private val clock: Clock) {
    /** @return 이번에 정리한 사용 건 수 */
    operator fun invoke(): Int = log.purgeClosed(clock.instant().minus(KEEP), BATCH)

    companion object {
        const val BATCH = 500
        val KEEP: Duration = Duration.ofDays(30)
    }
}
