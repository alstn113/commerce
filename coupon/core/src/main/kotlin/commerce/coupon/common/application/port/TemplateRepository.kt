package commerce.coupon.common.application.port

import commerce.coupon.common.application.dto.FirstComeEvent
import commerce.coupon.common.domain.CouponTemplate
import commerce.coupon.common.domain.DiscountPolicy
import java.time.Instant

interface TemplateRepository {
    fun create(name: String, policy: DiscountPolicy, maxIssueCount: Int, validDays: Int, firstCome: Boolean, createdAt: Instant, waitingRoom: Boolean = false): Long
    /** 한도 안일 때만 발급 수 +1(선착순 발급 소비자용, DB가 최종 판정). 넘으면 false. */
    fun tryIncrementIssueCount(templateId: Long): Boolean
    /** 아직 끝나지 않은 선착순 이벤트(만든 시각 + 유효기간 + 하루 전) */
    fun openFirstComeEvents(now: Instant): List<FirstComeEvent>
    /** 잠그지 않고 읽은 발급 수(잠금 전 거르기용). 없으면 null. */
    fun issueCount(templateId: Long): Int?
    /** 통계 행을 잠그고 발급 수를 읽습니다(49: 발급의 핫로우). 없으면 null. */
    fun lockIssueCount(templateId: Long): Int?
    fun find(templateId: Long): CouponTemplate
    fun incrementIssueCount(templateId: Long)
}
