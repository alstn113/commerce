package com.commerce.display.viewing.infra.persistence.repository

import com.commerce.display.exhibition.domain.DisplayStatus
import com.commerce.display.viewing.domain.ExhibitionHead
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

@Repository
class ExhibitionHeadQueryRepository(private val jdbcClient: JdbcClient) {
    fun findHead(exhibitionId: Long): HeadReadResult {
        return jdbcClient
            .sql(FIND_HEAD_SQL)
            .param(exhibitionId)
            .query { resultSet, _ -> resultOf(resultSet) }
            .single()
    }

    private fun resultOf(resultSet: ResultSet): HeadReadResult {
        val databaseNow = instantOf(resultSet, "db_now")
        val status = resultSet.getString("status") ?: return HeadReadResult(head = null, databaseNow = databaseNow)
        return HeadReadResult(
            head = ExhibitionHead(
                status = DisplayStatus.valueOf(status),
                startAt = instantOf(resultSet, "start_at"),
                endAt = instantOf(resultSet, "end_at"),
                contentVersion = resultSet.getLong("content_version"),
                minServeVersion = resultSet.getLong("min_serve_version"),
            ),
            databaseNow = databaseNow,
        )
    }

    private fun instantOf(resultSet: ResultSet, column: String): Instant {
        return resultSet.getObject(column, LocalDateTime::class.java).toInstant(ZoneOffset.UTC)
    }

    companion object {
        private const val FIND_HEAD_SQL = """
            SELECT NOW(6) AS db_now, exhibition.status, exhibition.start_at, exhibition.end_at,
                   exhibition.content_version, exhibition.min_serve_version
            FROM (SELECT 1) anchor
            LEFT JOIN exhibitions exhibition ON exhibition.id = ?
        """
    }
}
