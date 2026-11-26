package commerce.coupon.application

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock

/**
 * 선착순 응모. DB를 건드리지 않습니다: Redis가 1인 1장·한도를 한 번에 판정하고, 당첨이면 큐에 넣고 "접수"(202)로 답합니다.
 * 실무: 올리브영·배민·토스 모두 "Redis 판정 → 큐 → 워커가 DB 기록".
 * 큐에 넣기가 실패해도 되돌리지 않습니다. 시간 초과는 "실패"가 아니라 "모름"이라, 되돌리면 같은 자리를 두 사람이 받습니다.
 * 당첨은 Redis에 응모 시각과 함께 남아 있으니 재발행 배치가 다시 보내고, 소비자는 멱등이라 두 번 와도 한 장입니다.
 */
@Service
class EnterFirstComeService(private val gate: FirstComeGatePort, private val queue: IssueRequestPort, private val clock: Clock) {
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
                runCatching { queue.publish(IssueRequest(templateId, userId, now)) }
                    .onFailure { log.warn("issue queue failed for t={} u={}, republish job will retry: {}", templateId, userId, it.message) }
                Reply(Reply.ACCEPTED, mapOf("status" to "ACCEPTED"))
            }
        }
    }
}

/**
 * 재발행: 당첨됐는데 1분이 지나도록 DB 결과가 없는 응모를 큐에 다시 넣습니다.
 * 큐 장애, 판정 직후 서버가 죽은 경우, 시간 초과로 "모름"이 된 경우를 모두 메웁니다(소비자가 멱등이라 중복은 한 장).
 * 응모 기록은 당첨자만이라 템플릿마다 많아야 한도만큼입니다.
 */
@Service
class RepublishFirstComeService(
    private val gate: FirstComeGatePort,
    private val entries: FirstComeEntryRepository,
    private val queue: IssueRequestPort,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /** @return 다시 보낸 수 */
    operator fun invoke(olderThan: java.time.Duration = java.time.Duration.ofMinutes(1)): Int {
        var sent = 0
        for (t in gate.openTemplates()) {
            gate.entriesBefore(t, clock.instant().minus(olderThan)).filter { (u, _) -> entries.find(t, u) == null }.forEach { (u, at) ->
                runCatching { queue.publish(IssueRequest(t, u, at)) }.onSuccess { sent++ }
                    .onFailure { log.warn("republish t={} u={} failed, next round: {}", t, u, it.message) }
            }
        }
        if (sent > 0) log.warn("republished {} first-come entries without a DB result", sent)
        return sent
    }
}

/**
 * 큐에서 받은 발급 요청을 DB에 반영. 키 = 템플릿이라 한 템플릿의 요청은 한 줄로 와서 통계 행 잠금 경합이 없습니다.
 * DB가 최종 판정: 한도 조건부 증가 + 1인 1장 UNIQUE. Redis가 장애로 값을 잃어 당첨자가 넘쳐도 여기서 막고 REJECTED로 남깁니다.
 * 같은 요청이 다시 와도(재전달) 이미 발급됐으면 그대로 ISSUED.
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
            coupons.findIdByIssueKey(key)?.let { entries.record(r.templateId, r.userId, "ISSUED", it, now); return@execute }
            if (!templates.tryIncrementIssueCount(r.templateId)) {
                log.warn("first-come over limit at DB t={} u={} (gate let more in than the limit)", r.templateId, r.userId)
                entries.record(r.templateId, r.userId, "REJECTED", null, now)
                return@execute
            }
            val t = templates.find(r.templateId)
            val id = coupons.insert(r.userId, r.templateId, t.expiresAt(now), "ISSUE", key, null, now)
            entries.record(r.templateId, r.userId, "ISSUED", id, now)
        }
    }
}

/** 응모 결과 조회: 발급됨 / 거절(한도 초과) / 처리 중(접수됨, 아직 DB 전) / 없음 */
@Service
class GetFirstComeEntryService(private val entries: FirstComeEntryRepository, private val gate: FirstComeGatePort) {
    operator fun invoke(templateId: Long, userId: Long): Reply {
        entries.find(templateId, userId)?.let { return Reply.ok("status" to it.status, "userCouponId" to it.userCouponId) }
        val pending = runCatching { gate.hasEntered(templateId, userId) }.getOrDefault(false)
        return Reply.ok("status" to if (pending) "PENDING" else "NONE")
    }
}
