package commerce.order.reconciliation.application.port

import commerce.order.reconciliation.application.dto.ReconItem
import java.time.Instant

// 저장소 포트. 조건부 전이는 이름으로 드러내고 성공 여부(Boolean)를 돌려줍니다: 경쟁하면 한쪽만 true.
interface ReconciliationRepository {
    fun startRun(kind: String, from: Instant, to: Instant, now: Instant): Long
    fun addItem(runId: Long, item: ReconItem, now: Instant)
    fun finishRun(runId: Long, checked: Int, mismatched: Int, summary: String, now: Instant)
    /** 이 종류의 마지막으로 끝난 회차의 구간 끝. 없으면 null. */
    fun lastFinishedTo(kind: String): Instant?
    /** from 이후에 시작하는, 끝난 회차들의 구간 시작 */
    fun finishedWindowsFrom(kind: String, from: Instant): List<Instant>
}
