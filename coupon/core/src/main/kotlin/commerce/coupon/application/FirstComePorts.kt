package commerce.coupon.application

import java.time.Instant

// 선착순 쿠폰(로드맵 2단계): 응모는 Redis가 판정하고 큐로 넘기며, 발급은 소비자가 DB에서 최종 판정합니다.

/**
 * 응모 판정(Redis). "이미 응모·한도·당첨 기록"을 한 번의 원자 연산으로 합니다. 장애면 예외.
 * 매진 요청은 아무것도 남기지 않고, 당첨은 응모 시각과 함께 남아 큐에 못 넣었어도 재발행 배치가 메웁니다.
 */
interface FirstComeGatePort {
    enum class Entry { WON, ALREADY, SOLD_OUT, NOT_FIRST_COME }
    fun open(templateId: Long, maxIssueCount: Int, until: Instant)
    fun enter(templateId: Long, userId: Long, now: Instant): Entry
    fun hasEntered(templateId: Long, userId: Long): Boolean
    /** 열려 있는 선착순 템플릿 */
    fun openTemplates(): List<Long>
    /** before보다 먼저 당첨된 응모(사용자 → 응모 시각) */
    fun entriesBefore(templateId: Long, before: Instant): Map<Long, Instant>
}

data class IssueRequest(val templateId: Long, val userId: Long, val requestedAt: Instant)

/** 발급 요청을 큐에 넣음. 확인(ack)을 못 받으면 예외(결과는 "모름": 늦게 들어갔을 수 있음). */
interface IssueRequestPort {
    fun publish(r: IssueRequest)
}

/** 응모 결과(소비자가 기록). status: ISSUED / REJECTED */
data class FirstComeResult(val status: String, val userCouponId: Long?)

interface FirstComeEntryRepository {
    fun record(templateId: Long, userId: Long, status: String, userCouponId: Long?, now: Instant)
    fun find(templateId: Long, userId: Long): FirstComeResult?
}
