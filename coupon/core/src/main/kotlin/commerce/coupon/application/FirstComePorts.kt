package commerce.coupon.application

import java.time.Instant

// 선착순 쿠폰(로드맵 2단계): 응모는 Redis가 판정하고, 당첨만 DB에 접수 기록 후 큐로 넘기며, 발급은 소비자가 DB에서 최종 판정합니다.

/** 응모 판정(Redis). "이미 응모·한도·당첨 기록·순번"을 한 번의 원자 연산으로. 장애면 예외. */
interface FirstComeGatePort {
    enum class Entry { WON, ALREADY, SOLD_OUT, NOT_FIRST_COME, NOT_ADMITTED }
    /**
     * 이미 열려 있으면 그대로 둠(다시 불러도 안전). 열 때 taken(이미 접수·발급된 사용자)으로 당첨 기록과 순번을 먼저 채움:
     * Redis를 잃고 다시 열 때 순번이 0부터면 "접수인데 거절"이 생기기 때문(굿폰 설계: DB 스냅샷으로 새 세대 재구축).
     */
    fun open(templateId: Long, maxIssueCount: Int, until: Instant, taken: List<Long> = emptyList(), waitingRoom: Boolean = false)
    fun isOpen(templateId: Long): Boolean
    fun enter(templateId: Long, userId: Long, now: Instant): Entry
}

data class IssueRequest(val templateId: Long, val userId: Long, val requestedAt: Instant)

/** 발급 요청을 큐에 넣음. 확인(ack)을 못 받으면 예외(결과는 "모름": 늦게 들어갔을 수 있음). */
interface IssueRequestPort {
    fun publish(r: IssueRequest)
}

/** 응모 결과. status: ACCEPTED(접수, 발급 전) / ISSUED / REJECTED(DB 한도 초과) */
data class FirstComeResult(val status: String, val userCouponId: Long?)

interface FirstComeEntryRepository {
    /** 당첨 접수 기록(202 전에). 이미 있으면 그대로. 당첨자만 쓰므로 많아야 한도만큼, 한 사람 한 행이라 잠금 경합 없음. */
    fun accept(templateId: Long, userId: Long, at: Instant)
    /** 최종 결과. 한 번 ISSUED면 뒤집지 않음(늦은 중복 처리가 REJECTED로 덮지 않게). */
    fun decide(templateId: Long, userId: Long, status: String, userCouponId: Long?, now: Instant)
    fun find(templateId: Long, userId: Long): FirstComeResult?
    /** 재발행 차례가 된(다음 시도 시각이 지난) 접수, 최대 limit개 */
    fun dueForRepublish(now: Instant, limit: Int): List<IssueRequest>
    /** 재발행했음을 기록하고 다음 시도 시각을 뒤로(지수 백오프). @return 지금까지 시도 횟수 */
    fun markRepublished(templateId: Long, userId: Long, next: Instant): Int
    /** 이 이벤트에서 이미 자리를 가진 사용자(접수·발급) */
    fun takenUsers(templateId: Long): List<Long>
}

/** 열어야 할 선착순 이벤트(DB 기준): 응모 판정용 한도를 Redis에 다시 여는 데 씀 */
data class FirstComeEvent(val templateId: Long, val maxIssueCount: Int, val until: Instant, val waitingRoom: Boolean = false)

/**
 * 대기열(로드맵 3단계, 입장 제한). 줄 서기 → 입장 배치가 정해진 속도로 앞에서부터 입장권(유효 시간) → 입장권이 있어야 응모.
 * 실무: G마켓 Redcarpet(Redis Sorted Set 대기·진행), Cloudflare·Shopify 입장 제어. 재고·쿠폰은 세지 않고 들어오는 양만 조절합니다.
 */
interface WaitingRoomPort {
    sealed interface Position {
        data class Waiting(val rank: Long) : Position
        /** @param remainingMs 입장권이 남은 시간(Redis 시계 기준) */
        data class Admitted(val remainingMs: Long) : Position
        data object SoldOut : Position
        data object None : Position
        data object NoQueue : Position
        data object Recovering : Position // 일부 키 유실로 닫힘(평상시 NONE과 구분)
    }
    /** 줄 서기(이미 서 있으면 그 자리 그대로) */
    fun join(templateId: Long, userId: Long): Position
    fun position(templateId: Long, userId: Long): Position
    /** 이번 1초에 아직 안 했으면 앞에서부터 최대 n명 입장(이벤트 전체에서 1초에 한 번, 서버가 여러 대여도). @return 입장시킨 수 */
    fun admit(templateId: Long, n: Int, passFor: java.time.Duration): Int
}
