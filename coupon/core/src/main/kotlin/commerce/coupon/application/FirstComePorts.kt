package commerce.coupon.application

import java.time.Instant

// 선착순 쿠폰(로드맵 2단계): 응모는 Redis가 판정하고 큐로 넘기며, 발급은 소비자가 DB에서 최종 판정합니다.

/** 응모 판정(Redis). 1인 1장과 한도를 원자 연산으로 거릅니다. 장애면 예외. */
interface FirstComeGatePort {
    enum class Entry { WON, ALREADY, SOLD_OUT, NOT_FIRST_COME }
    fun open(templateId: Long, maxIssueCount: Int, until: Instant)
    fun enter(templateId: Long, userId: Long): Entry
    /** 당첨 뒤 큐에 못 넣었을 때 되돌림(그 자리는 다음 사람에게) */
    fun undo(templateId: Long, userId: Long)
    fun hasEntered(templateId: Long, userId: Long): Boolean
}

data class IssueRequest(val templateId: Long, val userId: Long, val requestedAt: Instant)

/** 발급 요청을 큐에 넣음. 확인(ack)을 받지 못하면 예외: 받은 뒤에만 "접수"라고 답합니다. */
interface IssueRequestPort {
    fun publish(r: IssueRequest)
}

/** 응모 결과(소비자가 기록). status: ISSUED / REJECTED */
data class FirstComeResult(val status: String, val userCouponId: Long?)

interface FirstComeEntryRepository {
    fun record(templateId: Long, userId: Long, status: String, userCouponId: Long?, now: Instant)
    fun find(templateId: Long, userId: Long): FirstComeResult?
}
