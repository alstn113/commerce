package commerce.order.payment.infra.tosspayments

import java.util.function.Predicate

class TossPaymentsFailurePredicate : Predicate<Throwable> {
    override fun test(throwable: Throwable): Boolean {
        if (throwable is PgTimeoutException) {
            return true
        }
        if (throwable !is TossPaymentsApiException) {
            return false
        }
        return throwable.httpStatus == TOO_MANY_REQUESTS || throwable.httpStatus >= SERVER_ERROR
    }

    companion object {
        const val TOO_MANY_REQUESTS = 429
        const val SERVER_ERROR = 500
    }
}
