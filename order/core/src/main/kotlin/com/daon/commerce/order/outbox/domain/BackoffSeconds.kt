package com.daon.commerce.order.outbox.domain

private const val MAX_BACKOFF_SECONDS = 60L
private const val MAX_DOUBLINGS = 6

fun backoffSeconds(attemptsSoFar: Int): Long {
    return (1L shl attemptsSoFar.coerceAtMost(MAX_DOUBLINGS)).coerceAtMost(MAX_BACKOFF_SECONDS)
}
