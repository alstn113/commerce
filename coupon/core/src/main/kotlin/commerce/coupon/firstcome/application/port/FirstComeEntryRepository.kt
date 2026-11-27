package commerce.coupon.firstcome.application.port

import commerce.coupon.firstcome.application.dto.FirstComeResult
import commerce.coupon.firstcome.application.dto.IssueFirstComeCommand
import java.time.Instant

interface FirstComeEntryRepository {
    /** 당첨 접수 기록(202 전에). 이미 있으면 그대로. 당첨자만 쓰므로 많아야 한도만큼, 한 사람 한 행이라 잠금 경합 없음. */
    fun accept(templateId: Long, userId: Long, at: Instant)
    /** 최종 결과. 한 번 ISSUED면 뒤집지 않음(늦은 중복 처리가 REJECTED로 덮지 않게). */
    fun decide(templateId: Long, userId: Long, status: String, userCouponId: Long?, now: Instant)
    fun find(templateId: Long, userId: Long): FirstComeResult?
    /** 재발행 차례가 된(다음 시도 시각이 지난) 접수, 최대 limit개 */
    fun dueForRepublish(now: Instant, limit: Int): List<IssueFirstComeCommand>
    /** 재발행했음을 기록하고 다음 시도 시각을 뒤로(지수 백오프). @return 지금까지 시도 횟수 */
    fun markRepublished(templateId: Long, userId: Long, next: Instant): Int
    /** 이 이벤트에서 이미 자리를 가진 사용자(접수·발급) */
    fun takenUsers(templateId: Long): List<Long>
}
