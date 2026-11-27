package commerce.coupon.firstcome.application

import commerce.coupon.common.application.port.FirstComeGate
import commerce.coupon.common.application.port.TemplateRepository
import commerce.coupon.firstcome.application.port.FirstComeEntryRepository
import commerce.coupon.firstcome.application.port.IssueRequestPublisher
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock
import java.time.Duration

/**
 * 선착순 복구 배치(30초마다, 여러 대가 돌아도 안전).
 * ① 열기: DB에는 있는데 Redis에 안 열린 이벤트를 엶(템플릿 만든 뒤 Redis 열기가 실패했거나 장애 조치로 키를 잃은 경우)
 * ② 재발행: 다음 시도 시각이 지난 접수를 큐에 다시 넣음(첫 시도는 접수 1분 뒤, 이후 지수 백오프, 10번이면 경보). 소비자가 멱등이라 중복은 한 장.
 */
@Service
class RepublishFirstComeService(
    private val gate: FirstComeGate,
    private val templates: TemplateRepository,
    private val entries: FirstComeEntryRepository,
    private val queue: IssueRequestPublisher,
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
