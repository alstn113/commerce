package commerce.coupon.application

import java.time.Instant

// 선착순 쿠폰(로드맵 2단계): 응모는 Redis가 판정하고, 당첨만 DB에 접수 기록 후 큐로 넘기며, 발급은 소비자가 DB에서 최종 판정합니다.

/** 응모 판정(Redis). "이미 응모·한도·당첨 기록·순번"을 한 번의 원자 연산으로. 장애면 예외. */
interface FirstComeGatePort {
    enum class Entry { WON, ALREADY, SOLD_OUT, NOT_FIRST_COME }
    /** 이미 열려 있으면 그대로 둠(다시 불러도 안전) */
    fun open(templateId: Long, maxIssueCount: Int, until: Instant)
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
    /** before보다 먼저 접수됐는데 아직 결과가 없는 응모(재발행 대상), 최대 limit개 */
    fun acceptedBefore(before: Instant, limit: Int): List<IssueRequest>
}

/** 열어야 할 선착순 이벤트(DB 기준): 응모 판정용 한도를 Redis에 다시 여는 데 씀 */
data class FirstComeEvent(val templateId: Long, val maxIssueCount: Int, val until: Instant)
