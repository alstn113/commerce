package commerce.order.outbox.domain

/** 재시도 간격: 1, 2, 4 … 최대 60초 */
fun backoffSeconds(attemptsSoFar: Int) = minOf(60L, 1L shl minOf(attemptsSoFar, 6))
