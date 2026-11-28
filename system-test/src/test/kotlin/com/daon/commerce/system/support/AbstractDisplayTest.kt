package com.daon.commerce.system.support

import com.daon.commerce.display.viewing.application.AssemblyLaneHandler
import com.daon.commerce.display.viewing.infra.cache.LocalExhibitionSnapshotCache
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry
import org.junit.jupiter.api.BeforeEach
import java.time.Duration

abstract class AbstractDisplayTest {
    val displayApi by lazy { Http { DisplayEnv.url } }

    val displayDatabase by lazy { DisplayEnv.database }

    val orderStub: OrderDisplayStub
        get() {
            return DisplayEnv.orderStub
        }

    @BeforeEach
    fun clean() {
        DisplayEnv.app
        DataCleaner.clean(displayDatabase)
        DisplayEnv.flushRedis()
        orderStub.reset()
        TestClock.reset()
        bean(LocalExhibitionSnapshotCache::class.java).clear()
        bean(AssemblyLaneHandler::class.java).clearFailures()
        bean(CircuitBreakerRegistry::class.java).allCircuitBreakers.forEach { circuitBreaker -> circuitBreaker.reset() }
    }

    fun insertExhibition(
        sections: List<SectionFixture>,
        status: String = "PUBLISHED",
        version: Long = 1,
        minServeVersion: Long = 1,
    ): Long {
        return DisplayFixtures.insertExhibition(
            database = displayDatabase,
            sections = sections,
            status = status,
            version = version,
            minServeVersion = minServeVersion,
        )
    }

    fun <T : Any> bean(type: Class<T>): T {
        return DisplayEnv.app.getBean(type)
    }

    fun eventually(timeout: Duration = Duration.ofSeconds(EVENTUAL_TIMEOUT_SECONDS), block: () -> Unit) {
        val deadline = System.nanoTime() + timeout.toNanos()
        while (true) {
            try {
                return block()
            } catch (error: AssertionError) {
                if (System.nanoTime() > deadline) {
                    throw error
                }
            }
            Thread.sleep(POLL_INTERVAL_MILLIS)
        }
    }

    companion object {
        private const val EVENTUAL_TIMEOUT_SECONDS = 20L
        private const val POLL_INTERVAL_MILLIS = 20L
    }
}
