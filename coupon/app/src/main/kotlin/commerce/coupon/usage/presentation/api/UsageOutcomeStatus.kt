package commerce.coupon.usage.presentation.api

import commerce.coupon.usage.application.dto.UsageOutcome
import org.springframework.http.HttpStatus

fun httpStatusOf(outcome: UsageOutcome): HttpStatus {
    return when (outcome) {
        UsageOutcome.RESERVED,
        UsageOutcome.CONFIRMED,
        UsageOutcome.RELEASED,
        UsageOutcome.RESTORED,
        UsageOutcome.NOT_RESTORED,
        UsageOutcome.COMPENSATED,
        -> HttpStatus.OK

        UsageOutcome.BAD_SEQ,
        UsageOutcome.BAD_REASON,
        UsageOutcome.BAD_FAULT,
        UsageOutcome.BAD_USAGE_ID,
        -> HttpStatus.BAD_REQUEST

        UsageOutcome.USAGE_NOT_FOUND,
        UsageOutcome.COUPON_NOT_FOUND,
        -> HttpStatus.NOT_FOUND

        UsageOutcome.NO_RESERVATION,
        UsageOutcome.ALREADY_CONFIRMED,
        UsageOutcome.USAGE_CLOSED,
        UsageOutcome.COUPON_HELD,
        -> HttpStatus.CONFLICT

        UsageOutcome.COUPON_EXPIRED,
        UsageOutcome.MIN_ORDER_AMOUNT_NOT_MET,
        UsageOutcome.AMOUNT_MISMATCH,
        UsageOutcome.IDEMPOTENCY_MISMATCH,
        -> HttpStatus.UNPROCESSABLE_CONTENT

        UsageOutcome.CONFIRM_PENDING -> HttpStatus.TOO_EARLY
    }
}
