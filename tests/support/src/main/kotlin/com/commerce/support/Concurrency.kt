package com.commerce.support

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private const val CONCURRENT_TIMEOUT_SECONDS = 30L

fun <T> concurrently(threadCount: Int, task: (Int) -> T): List<T> {
    val start = CountDownLatch(1)
    val pool = Executors.newFixedThreadPool(threadCount)
    val futures = (0 until threadCount).map { index ->
        pool.submit<T> {
            start.await()
            task(index)
        }
    }
    start.countDown()
    val results = futures.map { future -> future.get(CONCURRENT_TIMEOUT_SECONDS, TimeUnit.SECONDS) }
    pool.shutdown()
    return results
}
