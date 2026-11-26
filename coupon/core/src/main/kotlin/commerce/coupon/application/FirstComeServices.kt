package commerce.coupon.application

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Clock
import java.time.Duration

/**
 * 선착순 응모. 몰린 요청은 DB에 닿지 않습니다: Redis가 1인 1장·한도를 한 번에 판정하고, **당첨자만** DB에 접수를 기록한 뒤 큐에 넣고 202로 답합니다.
 * 202 ⇔ DB 접수 기록이 있음(리뷰 80).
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
            FirstComeGatePort.Entry.SOLD_OUT -> Reply.error(Reply.CONFLICT, "SOLD_OUT")
            FirstComeGatePort.Entry.NOT_ADMITTED -> Reply.error(Reply.FORBIDDEN, "NOT_ADMITTED") // 대기열 이벤트: 줄 서서 입장권을 받아야 응모
            // Redis엔 당첨인데 DB 접수가 없으면(접수 기록 직전에 서버가 죽었거나 DB가 실패) 같은 사람의 재시도로 이어서 접수
            FirstComeGatePort.Entry.ALREADY -> {
                val existing = try { entries.find(templateId, userId) } catch (e: Exception) {
                    log.warn("first-come entry lookup failed t={} u={}: {}", templateId, userId, e.message)
                    return Reply.error(Reply.UNAVAILABLE, "ACCEPT_UNAVAILABLE")
                }
                if (existing == null) accept(templateId, userId, now) else Reply.error(Reply.CONFLICT, "ALREADY_ENTERED")
            }
            FirstComeGatePort.Entry.WON -> accept(templateId, userId, now)
        }
    }

    /** 202의 기준은 DB 접수 기록. 기록되면 큐 발행은 실패·모름이어도 재발행 배치가 메움. 기록이 안 되면 503(자리는 남아 재시도로 이어짐). */
    private fun accept(templateId: Long, userId: Long, now: java.time.Instant): Reply {
        try {
            entries.accept(templateId, userId, now)
        } catch (e: Exception) {
            log.warn("first-come accept record failed t={} u={}, retry will resume: {}", templateId, userId, e.message)
            return Reply.error(Reply.UNAVAILABLE, "ACCEPT_UNAVAILABLE")
        }
        runCatching { queue.publish(IssueRequest(templateId, userId, now)) }
            .onFailure { log.warn("issue queue failed t={} u={}, republish job will retry: {}", templateId, userId, it.message) }
        return Reply(Reply.ACCEPTED, mapOf("status" to "ACCEPTED"))
    }
}

/**
 * 선착순 복구 배치(30초마다, 여러 대가 돌아도 안전).
 * ① 열기: DB에는 있는데 Redis에 안 열린 이벤트를 엶(템플릿 만든 뒤 Redis 열기가 실패했거나 장애 조치로 키를 잃은 경우)
 * ② 재발행: 다음 시도 시각이 지난 접수를 큐에 다시 넣음(첫 시도는 접수 1분 뒤, 이후 지수 백오프, 10번이면 경보). 소비자가 멱등이라 중복은 한 장.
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
    /**
     * 망가진 이벤트를 처음 본 시각. 한 번 더 본 뒤에야 재구축: 그사이 Redis 판정을 이미 통과한 요청이 DB 접수를 끝내 재구축에 포함되게(굿폰: 진행 중 접수가 끝나길 기다린 뒤 새 세대).
     * 알려진 한계: 판정과 DB 접수 사이에서 10초 넘게 멈춘 요청은 재구축에서 빠질 수 있음(두 사람이 202, DB는 한도만큼만 발급).
     * 막으려면 세대 토큰 + 조건부 접수가 필요한데, 그 정도 멈춤은 보통 타임아웃이라 학습 범위에선 두지 않음. 인스턴스별 메모리라 여러 대 조율은 운영 전 과제.
     */
    private val brokenSince = java.util.concurrent.ConcurrentHashMap<Long, java.time.Instant>()

    /** @return 다시 보낸 수 */
    operator fun invoke(): Int {
        val now = clock.instant()
        val events = templates.openFirstComeEvents(now)
        brokenSince.keys.retainAll(events.map { it.templateId }.toSet()) // 끝난 이벤트의 기록은 버림
        events.forEach { e ->
            val open = runCatching { gate.isOpen(e.templateId) }.getOrDefault(true)
            if (open) { brokenSince.remove(e.templateId); return@forEach }
            val since = brokenSince.putIfAbsent(e.templateId, now) ?: now
            if (Duration.between(since, now) < REBUILD_GRACE) return@forEach // 다음 회차에(그동안 응모는 닫혀 있음)
            // Redis를 잃었으면 DB 기준(이미 접수·발급된 사람)으로 당첨 기록과 순번을 채운 뒤 정확한 종료 시각으로 엶
            runCatching { gate.open(e.templateId, e.maxIssueCount, e.until, entries.takenUsers(e.templateId), e.waitingRoom) }
                .onSuccess { brokenSince.remove(e.templateId); log.warn("first-come event {} was broken in Redis, rebuilt from DB and opened", e.templateId) }
        }
        var sent = 0
        entries.dueForRepublish(now, BATCH).forEach { r ->
            runCatching { queue.publish(r) }.onSuccess { sent++ }.onFailure { log.warn("republish t={} u={} failed: {}", r.templateId, r.userId, it.message) }
            // 성공·실패 모두 다음 시도를 뒤로(1분 → 2 → 4 … 최대 30분): 오래된 몇 건이 계속 앞을 막지 않게
            val tries = runCatching { entries.markRepublished(r.templateId, r.userId, now) } // 다음 시각은 저장소가 횟수로 계산
                .onFailure { log.warn("republish t={} u={} could not be pushed back", r.templateId, r.userId, it) }.getOrDefault(0)
            if (tries == ALERT_AFTER) log.error("ALERT first-come entry t={} u={} republished {} times without a result", r.templateId, r.userId, tries)
        }
        if (sent > 0) log.warn("republished {} first-come entries without a result", sent)
        return sent
    }

    companion object {
        const val BATCH = 500; const val ALERT_AFTER = 10
        /** 요청 하나가 판정 → DB 접수까지 걸리는 최대 시간보다 길게(Kafka 대기 포함 수 초). 배치가 30초마다라 실제론 다음 회차 */
        val REBUILD_GRACE: Duration = Duration.ofSeconds(10)
    }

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
