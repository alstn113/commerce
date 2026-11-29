package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.exhibition.application.ExhibitionRepository
import com.daon.commerce.display.exhibition.domain.Exhibition
import io.mockk.every
import io.mockk.mockk
import java.util.concurrent.locks.LockSupport

class AssemblyHarness(queueCapacity: Int = 32, chunkSize: Int = 100) {
    val monotonicClock = FakeMonotonicClock()
    val clock = FakeClock()
    val productCardReader = FakeProductCardReader()
    val snapshotStore = InMemoryExhibitionSnapshotStore()
    val statistics = ViewingStatistics(monotonicClock)
    val exhibitionRepository = mockk<ExhibitionRepository>()
    val policy = viewingPolicyOf(queueCapacity = queueCapacity, chunkSize = chunkSize)
    val lane = AssemblyLaneHandler(monotonicClock, policy, statistics)
    val handler = AssembleExhibitionHandler(
        assemblyLaneHandler = lane,
        exhibitionRepository = exhibitionRepository,
        exhibitionSnapshotStore = snapshotStore,
        productCardReader = productCardReader,
        viewingPolicy = policy,
        clock = clock,
    )

    fun exhibitionExists(exhibition: Exhibition) {
        every { exhibitionRepository.find(exhibition.id) } returns exhibition
    }

    fun awaitUntil(timeoutMillis: Long = AWAIT_MILLIS, condition: () -> Boolean) {
        val deadline = System.nanoTime() + timeoutMillis * NANOS_PER_MILLI
        while (!condition()) {
            check(System.nanoTime() < deadline) { "조건이 ${timeoutMillis}ms 안에 참이 되지 않음" }
            LockSupport.parkNanos(NANOS_PER_MILLI)
        }
    }

    companion object {
        private const val AWAIT_MILLIS = 5_000L
        private const val NANOS_PER_MILLI = 1_000_000L
    }
}
