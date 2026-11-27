package com.daon.commerce.system.support

import org.springframework.jdbc.datasource.DelegatingDataSource
import java.sql.Connection
import java.sql.SQLException
import java.util.concurrent.atomic.AtomicInteger
import javax.sql.DataSource

class FlakyDataSource(delegate: DataSource) : DelegatingDataSource(delegate) {
    val connectionCount = AtomicInteger()

    @Volatile
    var failing = false

    override fun getConnection(): Connection {
        connectionCount.incrementAndGet()
        if (failing) {
            throw SQLException("database is down")
        }
        return super.getConnection()
    }
}
