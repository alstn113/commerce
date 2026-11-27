package com.daon.commerce.system.support

import java.time.Clock
import java.time.Duration
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicReference

class JitterOnlyCache<T : Any>(
    private val clock: Clock,
    private val ttl: Duration,
    private val jitter: Duration,
    private val loader: () -> T,
) {
    private class Entry<T>(
        val value: T,
        val expiresAtMillis: Long,
    )

    private val entry = AtomicReference<Entry<T>?>()

    fun get(): T {
        val cached = entry.get()
        if (cached != null && clock.millis() < cached.expiresAtMillis) {
            return cached.value
        }
        val loaded = loader()
        val jitterMillis = if (jitter.isZero) 0L else ThreadLocalRandom.current().nextLong(jitter.toMillis())
        entry.set(Entry(loaded, clock.millis() + ttl.toMillis() + jitterMillis))
        return loaded
    }
}
