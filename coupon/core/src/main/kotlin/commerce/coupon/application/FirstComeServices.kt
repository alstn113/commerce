package commerce.coupon.application

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration

/**
 * 선착순 응모. 몰린 요청은 DB에 닿지 않습니다: Redis가 1인 1장·한도를 한 번에 판정하고, **당첨자만** DB에 접수를 기록한 뒤 큐에 넣고 202로 답합니다.
 * 실무: 올리브영·배민·토스 모두 "Redis 판정 → 큐 → 워커가 DB 기록".
 * 접수를 DB에 먼저 남기는 이유: Redis 장애 조치로 당첨 기록이 사라져도, 큐에 못 들어간 202를 재발행 배치가 DB에서 찾아 다시 보냅니다(리뷰 78).
 * 큐 발행이 실패해도 되돌리지 않습니다. 시간 초과는 "실패"가 아니라 "모름"이라, 되돌리면 같은 자리를 두 사람이 받습니다.
 */
@Service
class EnterFirstComeService(
    private val gate: FirstComeGatePort,
    private val entries: FirstComeEntryRepository,
    private val queue: IssueRequestPort,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(templateId: Long, userId: Long): Reply {
        val now = clock.instant()
        val entry = try { gate.enter(templateId, userId, now) } catch (e: Exception) {
            // 선착순은 Redis가 판정해야 합니다. DB로 대신 받으면 몰린 요청이 그대로 통계 행 잠금에 섭니다(닫힌 쪽으로 실패).
            log.warn("first-come gate unavailable: {}", e.message)
            return Reply.error(Reply.UNAVAILABLE, "GATE_UNAVAILABLE")
        }
        return when (entry) {
            FirstComeGatePort.Entry.NOT_FIRST_COME -> Reply.error(Reply.NOT_FOUND, "NOT_FIRST_COME")
            FirstComeGatePort.Entry.ALREADY -> Reply.error(Reply.CONFLICT, "ALREADY_ENTERED")
            FirstComeGatePort.Entry.SOLD_OUT -> Reply.error(Reply.CONFLICT, "SOLD_OUT")
            FirstComeGatePort.Entry.WON -> {
                val recorded = runCatching { entries.accept(templateId, userId, now) }
                    .onFailure { log.warn("first-come accept record failed t={} u={}: {}", templateId, userId, it.message) }.isSuccess
                val published = runCatching { queue.publish(IssueRequest(templateId, userId, now)) }
                    .onFailure { log.warn("issue queue failed t={} u={}: {}", templateId, userId, it.message) }.isSuccess
                if (recorded || published) Reply(Reply.ACCEPTED, mapOf("status" to "ACCEPTED"))
                else {
                    // DB도 큐도 안 됨: 이 당첨은 어디에도 남지 않아 202를 약속할 수 없음(자리는 비어 덜 발급됨 → 초과 발급보다 안전)
                    log.error("ALERT first-come win lost t={} u={}: neither DB nor queue available", templateId, userId)
                    Reply.error(Reply.UNAVAILABLE, "QUEUE_UNAVAILABLE")
                }
            }
        }
    }
}

/**
 * 선착순 복구 배치(30초마다, 여러 대가 돌아도 안전).
 * ① 열기: DB에는 있는데 Redis에 안 열린 이벤트를 엶(템플릿 만든 뒤 Redis 열기가 실패했거나 장애 조치로 키를 잃은 경우)
 * ② 재발행: 1분 넘게 결과가 없는 접수를 큐에 다시 넣음(큐 장애, 판정 직후 서버가 죽음, "모름"). 소비자가 멱등이라 중복은 한 장.
 */
@Service
class RepublishFirstComeService(
    private val gate: FirstComeGatePort,
    private val templates: TemplateRepository,
    private val entries: FirstComeEntryRepository,
    private val queue: IssueRequestPort,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** @return 다시 보낸 수 */
    operator fun invoke(olderThan: Duration = Duration.ofMinutes(1)): Int {
        val now = clock.instant()
        templates.openFirstComeEvents(now).filter { runCatching { !gate.isOpen(it.templateId) }.getOrDefault(false) }.forEach {
            runCatching { gate.open(it.templateId, it.maxIssueCount, it.until) }.onSuccess { _ -> log.warn("first-come event {} was not open in Redis, opened", it.templateId) }
        }
        var sent = 0
        entries.acceptedBefore(now.minus(olderThan), BATCH).forEach { r ->
            runCatching { queue.publish(r) }.onSuccess { sent++ }.onFailure { log.warn("republish t={} u={} failed, next round: {}", r.templateId, r.userId, it.message) }
        }
        if (sent > 0) log.warn("republished {} first-come entries without a result", sent)
        return sent
    }

    companion object { const val BATCH = 500 }
}

/**
 * 큐에서 받은 발급 요청을 DB에 반영. 키 = 템플릿이라 한 템플릿의 요청은 한 줄로 와서 통계 행 잠금 경합이 없습니다.
 * DB가 최종 판정: 한도 조건부 증가 + 1인 1장 UNIQUE. Redis가 장애로 값을 잃어 당첨자가 넘쳐도 여기서 막고 REJECTED로 남깁니다.
 * 같은 요청이 다시 와도(재전달·재발행) 이미 발급됐으면 그대로 ISSUED.
 */
@Service
class IssueFirstComeService(
    private val templates: TemplateRepository,
    private val coupons: UserCouponRepository,
    private val entries: FirstComeEntryRepository,
    private val tx: TransactionTemplate,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(r: IssueRequest) {
        tx.execute {
            val now = clock.instant()
            val key = commerce.coupon.domain.issueKeyOf(r.userId, r.templateId)
            coupons.findIdByIssueKey(key)?.let { entries.decide(r.templateId, r.userId, "ISSUED", it, now); return@execute }
            if (!templates.tryIncrementIssueCount(r.templateId)) {
                log.warn("first-come over limit at DB t={} u={} (gate let more in than the limit)", r.templateId, r.userId)
                entries.decide(r.templateId, r.userId, "REJECTED", null, now)
                return@execute
            }
            val t = templates.find(r.templateId)
            val id = coupons.insert(r.userId, r.templateId, t.expiresAt(now), "ISSUE", key, null, now)
            entries.decide(r.templateId, r.userId, "ISSUED", id, now)
        }
    }
}

/** 응모 결과 조회: 발급됨 / 거절(한도 초과) / 처리 중(접수됨, 발급 전) / 없음. DB만 봅니다. */
@Service
class GetFirstComeEntryService(private val entries: FirstComeEntryRepository) {
    operator fun invoke(templateId: Long, userId: Long): Reply {
        val r = entries.find(templateId, userId) ?: return Reply.ok("status" to "NONE")
        return Reply.ok("status" to if (r.status == "ACCEPTED") "PENDING" else r.status, "userCouponId" to r.userCouponId)
    }
}
