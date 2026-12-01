package com.commerce.support

import org.springframework.jdbc.core.simple.JdbcClient

object DataCleaner {
    private const val DELETE_ROW_LIMIT = 500

    fun clean(jdbcClient: JdbcClient) {
        val tables = jdbcClient
            .sql(
                """
                SELECT table_name, auto_increment
                FROM information_schema.tables
                WHERE table_schema = DATABASE()
                  AND table_type = 'BASE TABLE'
                  AND table_name <> 'flyway_schema_history'
                """.trimIndent(),
            ).query { resultSet, _ -> TableState(resultSet.getString(1), resultSet.getLong(2)) }
            .list()
        check(tables.isNotEmpty()) { "정리할 테이블이 없음: 스키마가 안 만들어졌거나 다른 DB를 보고 있음" }
        val rowCounts = cappedRowCounts(jdbcClient, tables)
        tables.forEach { table ->
            val rows = rowCounts.getValue(table.name)
            if (rows > DELETE_ROW_LIMIT) {
                jdbcClient.sql("TRUNCATE TABLE `${table.name}`").update()
                return@forEach
            }
            if (rows > 0) {
                jdbcClient.sql("DELETE FROM `${table.name}`").update()
            }
            if (table.autoIncrement > 1) {
                jdbcClient.sql("ALTER TABLE `${table.name}` AUTO_INCREMENT = 1").update()
            }
        }
    }

    // 왜: TRUNCATE는 빈 테이블에도 테이블을 새로 만드는 DDL이라 테이블마다 약 10ms라서, 행이 적으면 DELETE로 지우고 자동 증가 값이 올라간 테이블만 1로 되돌린다(행이 많으면 TRUNCATE). 자동 증가 값은 information_schema 통계 캐시를 끈 Containers.mysql에서만 믿을 수 있다
    private fun cappedRowCounts(jdbcClient: JdbcClient, tables: List<TableState>): Map<String, Int> {
        val query = tables.joinToString(" UNION ALL ") { table ->
            "SELECT '${table.name}', COUNT(*) FROM (SELECT 1 FROM `${table.name}` LIMIT ${DELETE_ROW_LIMIT + 1}) AS capped"
        }
        return jdbcClient
            .sql(query)
            .query { resultSet, _ -> resultSet.getString(1) to resultSet.getInt(2) }
            .list()
            .toMap()
    }

    private class TableState(val name: String, val autoIncrement: Long)
}
