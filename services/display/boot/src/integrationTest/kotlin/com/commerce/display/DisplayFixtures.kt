package com.commerce.display

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.support.GeneratedKeyHolder
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

object DisplayFixtures {
    val PAGE_START: Instant = Instant.parse("2026-11-25T00:00:00Z")
    val PAGE_END: Instant = Instant.parse("2036-12-31T00:00:00Z")

    fun insertExhibition(
        database: JdbcClient,
        sections: List<SectionFixture>,
        status: String = "PUBLISHED",
        version: Long = 1,
        minServeVersion: Long = 1,
        startAt: Instant = PAGE_START,
        endAt: Instant = PAGE_END,
    ): Long {
        val exhibitionId = insertReturningId(
            database = database,
            sql =
            """
            INSERT INTO exhibitions(title, status, start_at, end_at, content_version, min_serve_version)
            VALUES ('겨울 맞이 기획전', ?, ?, ?, ?, ?)
            """.trimIndent(),
            parameters = listOf(status, utc(startAt), utc(endAt), version, minServeVersion),
        )
        sections.forEachIndexed { index, section ->
            insertSection(database, exhibitionId, index, section)
        }
        return exhibitionId
    }

    private fun insertSection(
        database: JdbcClient,
        exhibitionId: Long,
        index: Int,
        section: SectionFixture,
    ) {
        val sectionId = insertReturningId(
            database = database,
            sql =
            """
            INSERT INTO exhibition_sections(exhibition_id, title, sort_order, status, start_at, end_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            parameters = listOf(
                exhibitionId,
                section.title,
                index,
                section.status,
                utc(section.startAt),
                utc(section.endAt),
            ),
        )
        section.productIds.forEachIndexed { position, productId ->
            database
                .sql("INSERT INTO exhibition_section_products(section_id, product_id, sort_order) VALUES (?, ?, ?)")
                .params(sectionId, productId, position)
                .update()
        }
    }

    private fun insertReturningId(database: JdbcClient, sql: String, parameters: List<Any>): Long {
        val keyHolder = GeneratedKeyHolder()
        database.sql(sql).params(parameters).update(keyHolder)
        return checkNotNull(keyHolder.key).toLong()
    }

    private fun utc(instant: Instant): LocalDateTime {
        return LocalDateTime.ofInstant(instant, ZoneOffset.UTC)
    }
}
