package commerce.order.payment.infra.toss

import java.util.function.Predicate

class TossFailurePredicate : Predicate<Throwable> {
    override fun test(throwable: Throwable): Boolean {
        if (throwable is PgTimeoutException) {
            return true
        }
        if (throwable !is TossApiException) {
            return false
        }
        return throwable.httpStatus == TOO_MANY_REQUESTS || throwable.httpStatus >= SERVER_ERROR
    }

    companion object {
        const val TOO_MANY_REQUESTS = 429
        const val SERVER_ERROR = 500
    }
}
