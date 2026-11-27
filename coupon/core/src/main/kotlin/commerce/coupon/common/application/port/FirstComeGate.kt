package commerce.coupon.common.application.port

import java.time.Instant

// 선착순 쿠폰(로드맵 2단계): 응모는 Redis가 판정하고, 당첨만 DB에 접수 기록 후 큐로 넘기며, 발급은 소비자가 DB에서 최종 판정합니다.

/** 응모 판정(Redis). "이미 응모·한도·당첨 기록·순번"을 한 번의 원자 연산으로. 장애면 예외. */
interface FirstComeGate {
    enum class Entry { WON, ALREADY, SOLD_OUT, NOT_FIRST_COME, NOT_ADMITTED }
    /**
     * 이미 열려 있으면 그대로 둠(다시 불러도 안전). 열 때 taken(이미 접수·발급된 사용자)으로 당첨 기록과 순번을 먼저 채움:
     * Redis를 잃고 다시 열 때 순번이 0부터면 "접수인데 거절"이 생기기 때문(굿폰 설계: DB 스냅샷으로 새 세대 재구축).
     */
    fun open(templateId: Long, maxIssueCount: Int, until: Instant, taken: List<Long> = emptyList(), waitingRoom: Boolean = false)
    fun isOpen(templateId: Long): Boolean
    fun enter(templateId: Long, userId: Long, now: Instant): Entry
}
