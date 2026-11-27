package com.daon.commerce.order.payment.infra.tosspayments

import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import java.util.function.Predicate

class TossPaymentsFailurePredicate : Predicate<Throwable> {
    override fun test(throwable: Throwable): Boolean {
        if (throwable is PgTimeoutException) {
            return true
        }
        if (throwable !is TossPaymentsApiException) {
            return false
        }
        val status = HttpStatusCode.valueOf(throwable.httpStatus)
        return status.isSameCodeAs(HttpStatus.TOO_MANY_REQUESTS) || status.is5xxServerError
    }
}
