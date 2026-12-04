package com.commerce.support

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private const val CONCURRENT_TIMEOUT_SECONDS = 30L

fun <T> concurrently(threadCount: Int, task: (Int) -> T): List<T> {
    val start = CountDownLatch(1)
    val pool = Executors.newFixedThreadPool(threadCount)
    // 왜: 한 작업이 시간 초과·예외로 끝나도 남은 스레드를 다음 시험까지 끌고 가지 않게 항상 끊음
    try {
        val futures = (0 until threadCount).map { index ->
            pool.submit<T> {
                start.await()
                task(index)
            }
        }
        start.countDown()
        return futures.map { future -> future.get(CONCURRENT_TIMEOUT_SECONDS, TimeUnit.SECONDS) }
    } finally {
        pool.shutdownNow()
    }
}
