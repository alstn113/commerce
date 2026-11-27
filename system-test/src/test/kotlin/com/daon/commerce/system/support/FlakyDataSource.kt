package com.daon.commerce.system.support

import org.springframework.jdbc.datasource.DelegatingDataSource
import java.sql.Connection
import java.sql.SQLException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import javax.sql.DataSource

class FlakyDataSource(delegate: DataSource) : DelegatingDataSource(delegate) {
    val connectionCount = AtomicInteger()
    val interruptedWhileHanging = AtomicInteger()
    private val hangs = ConcurrentLinkedQueue<CountDownLatch>()

    @Volatile
    var failing = false

    fun hangNextConnection(): CountDownLatch {
        return CountDownLatch(1).also { release -> hangs.add(release) }
    }

    override fun getConnection(): Connection {
        connectionCount.incrementAndGet()
        if (failing) {
            throw SQLException("database is down")
        }
        hangs.poll()?.let { release -> awaitRelease(release) }
        return super.getConnection()
    }

    private fun awaitRelease(release: CountDownLatch) {
        try {
            release.await()
        } catch (interrupted: InterruptedException) {
            interruptedWhileHanging.incrementAndGet()
            throw SQLException("interrupted while waiting for a connection", interrupted)
        }
    }
}
