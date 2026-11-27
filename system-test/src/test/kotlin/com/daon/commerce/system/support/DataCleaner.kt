package com.daon.commerce.system.support

import org.springframework.jdbc.core.simple.JdbcClient

object DataCleaner {
    fun clean(jdbcClient: JdbcClient) {
        val tables = jdbcClient
            .sql(
                """
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = DATABASE()
                  AND table_type = 'BASE TABLE'
                  AND table_name <> 'flyway_schema_history'
                """.trimIndent(),
            ).query(String::class.java)
            .list()
        check(tables.isNotEmpty()) { "정리할 테이블이 없음: 스키마가 안 만들어졌거나 다른 DB를 보고 있음" }
        tables.forEach { table -> jdbcClient.sql("TRUNCATE TABLE `$table`").update() }
    }
}
