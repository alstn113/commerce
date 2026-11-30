package com.commerce.e2e

import com.commerce.support.eventually

private const val POLL_INTERVAL_MILLIS = 200L

fun eventually(timeoutMs: Long = 30_000, check: () -> Unit) {
    eventually(timeoutMillis = timeoutMs, pollIntervalMillis = POLL_INTERVAL_MILLIS, block = check)
}
