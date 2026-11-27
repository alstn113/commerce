package com.daon.commerce.order.common.infra.persistence

import com.daon.commerce.order.common.application.port.JobLockPort
import org.springframework.stereotype.Component
import java.sql.Connection
import javax.sql.DataSource

@Component
class MySqlJobLock(private val dataSource: DataSource) : JobLockPort {
    override fun runAlone(
        name: String,
        block: () -> Unit,
    ): Boolean {
        return dataSource.connection.use { connection ->
            if (!acquire(connection, name)) {
                return false
            }
            try {
                block()
            } finally {
                release(connection, name)
            }
            true
        }
    }

    private fun acquire(
        connection: Connection,
        name: String,
    ): Boolean {
        return connection.prepareStatement("SELECT GET_LOCK(?, 0)").use { statement ->
            statement.setString(1, name)
            statement.executeQuery().use { resultSet -> resultSet.next() && resultSet.getInt(1) == 1 }
        }
    }

    private fun release(
        connection: Connection,
        name: String,
    ) {
        connection.prepareStatement("SELECT RELEASE_LOCK(?)").use { statement ->
            statement.setString(1, name)
            statement.executeQuery().close()
        }
    }
}
