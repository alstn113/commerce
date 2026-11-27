package commerce.order.common.infra.persistence

import org.springframework.jdbc.core.simple.JdbcClient
import java.sql.Timestamp
import java.time.Instant

internal fun Instant.ts(): Timestamp = Timestamp.from(this)

internal fun JdbcClient.lastId() = sql("SELECT LAST_INSERT_ID()").query(Long::class.java).single()
