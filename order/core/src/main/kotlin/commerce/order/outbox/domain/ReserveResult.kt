package commerce.order.outbox.domain

/** 예약 결과 */
sealed class ReserveResult {
    data class Reserved(val usageId: String, val discountAmount: Long) : ReserveResult()
    data class Refused(val status: Int, val reason: String) : ReserveResult()
    /** 예약됐는지 모름(응답 없음·5xx) */
    object Unknown : ReserveResult()
}
