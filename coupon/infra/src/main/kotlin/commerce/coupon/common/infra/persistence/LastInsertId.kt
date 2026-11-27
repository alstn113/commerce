package commerce.coupon.common.infra.persistence

import org.springframework.jdbc.core.simple.JdbcClient

internal fun JdbcClient.lastId() = sql("SELECT LAST_INSERT_ID()").query(Long::class.java).single()
