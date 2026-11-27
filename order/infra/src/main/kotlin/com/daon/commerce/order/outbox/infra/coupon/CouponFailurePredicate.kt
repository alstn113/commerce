package com.daon.commerce.order.outbox.infra.coupon

import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import java.util.function.Predicate

class CouponFailurePredicate : Predicate<Any> {
    override fun test(result: Any): Boolean {
        if (result !is ResponseEntity<*>) {
            return false
        }
        return result.statusCode.isSameCodeAs(HttpStatus.TOO_MANY_REQUESTS) || result.statusCode.is5xxServerError
    }
}
