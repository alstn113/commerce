package commerce.coupon.firstcome.application

import commerce.coupon.common.application.exception.CouponSoldOutException
import commerce.coupon.common.application.port.FirstComeGate
import commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import commerce.coupon.firstcome.application.exception.AlreadyEnteredException
import commerce.coupon.firstcome.application.exception.EntryAcceptUnavailableException
import commerce.coupon.firstcome.application.exception.FirstComeGateUnavailableException
import commerce.coupon.firstcome.application.exception.NotAdmittedException
import commerce.coupon.firstcome.application.exception.NotFirstComeException
import commerce.coupon.firstcome.application.port.FirstComeEntryRepository
import commerce.coupon.firstcome.application.port.IssueRequestPublisher
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock

/**
 * 선착순 응모. 몰린 요청은 DB에 닿지 않습니다: Redis가 1인 1장·한도를 한 번에 판정하고, **당첨자만** DB에 접수를 기록한 뒤 큐에 넣고 202로 답합니다.
 * 202 ⇔ DB 접수 기록이 있음(리뷰 80).
 * 실무: 올리브영·배민·토스 모두 "Redis 판정 → 큐 → 워커가 DB 기록".
 * 접수를 DB에 먼저 남기는 이유: Redis 장애 조치로 당첨 기록이 사라져도, 큐에 못 들어간 202를 재발행 배치가 DB에서 찾아 다시 보냅니다(리뷰 78).
 * 큐 발행이 실패해도 되돌리지 않습니다. 시간 초과는 "실패"가 아니라 "모름"이라, 되돌리면 같은 자리를 두 사람이 받습니다.
 */
@Service
class EnterFirstComeService(
    private val gate: FirstComeGate,
    private val entries: FirstComeEntryRepository,
    private val queue: IssueRequestPublisher,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(templateId: Long, userId: Long) {
        val now = clock.instant()
        val entry = try { gate.enter(templateId, userId, now) } catch (e: Exception) {
            // 선착순은 Redis가 판정해야 합니다. DB로 대신 받으면 몰린 요청이 그대로 통계 행 잠금에 섭니다(닫힌 쪽으로 실패).
            log.warn("first-come gate unavailable: {}", e.message)
            throw FirstComeGateUnavailableException(e)
        }
        when (entry) {
            FirstComeGate.Entry.NOT_FIRST_COME -> throw NotFirstComeException(templateId)
            FirstComeGate.Entry.SOLD_OUT -> throw CouponSoldOutException(templateId)
            FirstComeGate.Entry.NOT_ADMITTED -> throw NotAdmittedException(templateId, userId) // 대기열 이벤트: 줄 서서 입장권을 받아야 응모
            // Redis엔 당첨인데 DB 접수가 없으면(접수 기록 직전에 서버가 죽었거나 DB가 실패) 같은 사람의 재시도로 이어서 접수
            FirstComeGate.Entry.ALREADY -> {
                val existing = try { entries.find(templateId, userId) } catch (e: Exception) {
                    log.warn("first-come entry lookup failed t={} u={}: {}", templateId, userId, e.message)
                    throw EntryAcceptUnavailableException(e)
                }
                if (existing == null) accept(templateId, userId, now) else throw AlreadyEnteredException(templateId, userId)
            }
            FirstComeGate.Entry.WON -> accept(templateId, userId, now)
        }
    }

    /** 202의 기준은 DB 접수 기록. 기록되면 큐 발행은 실패·모름이어도 재발행 배치가 메움. 기록이 안 되면 503(자리는 남아 재시도로 이어짐). */
    private fun accept(templateId: Long, userId: Long, now: java.time.Instant) {
        try {
            entries.accept(templateId, userId, now)
        } catch (e: Exception) {
            log.warn("first-come accept record failed t={} u={}, retry will resume: {}", templateId, userId, e.message)
            throw EntryAcceptUnavailableException(e)
        }
        runCatching { queue.publish(IssueFirstComeCommand(templateId, userId, now)) }
            .onFailure { log.warn("issue queue failed t={} u={}, republish job will retry: {}", templateId, userId, it.message) }
    }
}
