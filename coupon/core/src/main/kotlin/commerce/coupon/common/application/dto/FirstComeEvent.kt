package commerce.coupon.common.application.dto

import java.time.Instant

/** 열어야 할 선착순 이벤트(DB 기준): 응모 판정용 한도를 Redis에 다시 여는 데 씀 */
data class FirstComeEvent(val templateId: Long, val maxIssueCount: Int, val until: Instant, val waitingRoom: Boolean = false)
