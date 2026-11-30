package com.daon.commerce.order.payment.domain

enum class AttemptStatus {
    RESERVING,
    READY,
    PAYING,
    UNKNOWN,
    APPROVED,
    RELEASING,
    CLOSED,
    CANCELED,
    MANUAL_REVIEW,
    ;

    val awaitingPgResult: Boolean
        get() {
            return this in RECONCILABLE || this == MANUAL_REVIEW
        }

    companion object {
        val RECONCILABLE: Set<AttemptStatus> = setOf(PAYING, UNKNOWN)

        fun afterRelease(usageId: String?): AttemptStatus {
            if (usageId == null) {
                return CLOSED
            }
            return RELEASING
        }
    }
}
