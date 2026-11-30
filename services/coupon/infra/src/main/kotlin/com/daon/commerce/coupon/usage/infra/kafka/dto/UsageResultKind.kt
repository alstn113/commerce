package com.daon.commerce.coupon.usage.infra.kafka.dto

import com.daon.commerce.coupon.usage.application.dto.UsageOutcome

enum class UsageResultKind {
    DONE,
    RETRY,
    BAD_REQUEST,
    NOT_FOUND,
    CONFLICT,
    UNPROCESSABLE,
    ;

    companion object {
        fun of(outcome: UsageOutcome): UsageResultKind {
            return when (outcome) {
                UsageOutcome.RESERVED,
                UsageOutcome.CONFIRMED,
                UsageOutcome.RELEASED,
                UsageOutcome.RESTORED,
                UsageOutcome.NOT_RESTORED,
                UsageOutcome.COMPENSATED,
                -> DONE

                UsageOutcome.CONFIRM_PENDING -> RETRY

                UsageOutcome.BAD_SEQ,
                UsageOutcome.BAD_USAGE_ID,
                -> BAD_REQUEST

                UsageOutcome.USAGE_NOT_FOUND,
                UsageOutcome.COUPON_NOT_FOUND,
                -> NOT_FOUND

                UsageOutcome.NO_RESERVATION,
                UsageOutcome.ALREADY_CONFIRMED,
                UsageOutcome.USAGE_CLOSED,
                UsageOutcome.COUPON_HELD,
                -> CONFLICT

                UsageOutcome.COUPON_EXPIRED,
                UsageOutcome.MIN_ORDER_AMOUNT_NOT_MET,
                UsageOutcome.AMOUNT_MISMATCH,
                UsageOutcome.IDEMPOTENCY_MISMATCH,
                -> UNPROCESSABLE
            }
        }
    }
}
