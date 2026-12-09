package com.commerce.display.exhibition.infra.persistence.repository

import com.commerce.display.exhibition.domain.DisplayStatus
import com.commerce.display.exhibition.domain.Exhibition
import com.commerce.display.exhibition.domain.ExhibitionOutline
import com.commerce.display.exhibition.domain.ExhibitionSection
import com.commerce.display.exhibition.domain.SectionType
import com.commerce.display.exhibition.domain.SelectionType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

@Repository
class ExhibitionQueryRepository(private val jdbcClient: JdbcClient) {
    fun findWithSections(exhibitionId: Long): Exhibition? {
        val rows = jdbcClient
            .sql(FIND_WITH_SECTIONS_SQL)
            .param(exhibitionId)
            .query { resultSet, _ -> ExhibitionRow.from(resultSet) }
            .list()
        val first = rows.firstOrNull() ?: return null
        val sections = rows
            .filter { row -> row.sectionId != null }
            .groupBy { row -> checkNotNull(row.sectionId) }
            .values
            .map { sectionRows -> sectionOf(sectionRows) }
        return Exhibition(
            id = first.id,
            title = first.title,
            status = first.status,
            startAt = first.startAt,
            endAt = first.endAt,
            version = first.contentVersion,
            minServeVersion = first.minServeVersion,
            sections = sections,
        )
    }

    fun findOutlines(before: Long?, size: Int): List<ExhibitionOutline> {
        return jdbcClient
            .sql(FIND_OUTLINES_SQL)
            .params(before ?: Long.MAX_VALUE, size)
            .query { resultSet, _ -> outlineOf(resultSet) }
            .list()
    }

    fun findPublishedStartingBetween(from: Instant, to: Instant): List<ExhibitionOutline> {
        return jdbcClient
            .sql(FIND_STARTING_SQL)
            .params(LocalDateTime.ofInstant(from, ZoneOffset.UTC), LocalDateTime.ofInstant(to, ZoneOffset.UTC))
            .query { resultSet, _ -> outlineOf(resultSet) }
            .list()
    }

    private fun outlineOf(resultSet: ResultSet): ExhibitionOutline {
        return ExhibitionOutline(
            id = resultSet.getLong("id"),
            title = resultSet.getString("title"),
            status = DisplayStatus.valueOf(resultSet.getString("status")),
            startAt = resultSet.getObject("start_at", LocalDateTime::class.java).toInstant(ZoneOffset.UTC),
            endAt = resultSet.getObject("end_at", LocalDateTime::class.java).toInstant(ZoneOffset.UTC),
            version = resultSet.getLong("content_version"),
            minServeVersion = resultSet.getLong("min_serve_version"),
        )
    }

    private fun sectionOf(rows: List<ExhibitionRow>): ExhibitionSection {
        val head = rows.first()
        return ExhibitionSection(
            title = checkNotNull(head.sectionTitle),
            type = checkNotNull(head.sectionType),
            selectionType = checkNotNull(head.selectionType),
            sortOrder = checkNotNull(head.sectionSortOrder),
            status = checkNotNull(head.sectionStatus),
            startAt = checkNotNull(head.sectionStartAt),
            endAt = checkNotNull(head.sectionEndAt),
            productIds = rows.mapNotNull { row -> row.productId },
        )
    }

    private data class ExhibitionRow(
        val id: Long,
        val title: String,
        val status: DisplayStatus,
        val startAt: Instant,
        val endAt: Instant,
        val contentVersion: Long,
        val minServeVersion: Long,
        val sectionId: Long?,
        val sectionType: SectionType?,
        val selectionType: SelectionType?,
        val sectionTitle: String?,
        val sectionSortOrder: Int?,
        val sectionStatus: DisplayStatus?,
        val sectionStartAt: Instant?,
        val sectionEndAt: Instant?,
        val productId: Long?,
    ) {
        companion object {
            fun from(resultSet: ResultSet): ExhibitionRow {
                val sectionId = resultSet.getObject("section_id") as Long?
                return ExhibitionRow(
                    id = resultSet.getLong("id"),
                    title = resultSet.getString("title"),
                    status = DisplayStatus.valueOf(resultSet.getString("status")),
                    startAt = instantOf(resultSet, "start_at"),
                    endAt = instantOf(resultSet, "end_at"),
                    contentVersion = resultSet.getLong("content_version"),
                    minServeVersion = resultSet.getLong("min_serve_version"),
                    sectionId = sectionId,
                    sectionType = resultSet.getString("section_type")?.let { name -> SectionType.valueOf(name) },
                    selectionType = resultSet.getString("selection_type")?.let { name -> SelectionType.valueOf(name) },
                    sectionTitle = resultSet.getString("section_title"),
                    sectionSortOrder = sectionId?.let { resultSet.getInt("section_sort_order") },
                    sectionStatus = resultSet.getString("section_status")?.let { name -> DisplayStatus.valueOf(name) },
                    sectionStartAt = sectionId?.let { instantOf(resultSet, "section_start_at") },
                    sectionEndAt = sectionId?.let { instantOf(resultSet, "section_end_at") },
                    productId = resultSet.getObject("product_id") as Long?,
                )
            }

            private fun instantOf(resultSet: ResultSet, column: String): Instant {
                return resultSet.getObject(column, LocalDateTime::class.java).toInstant(ZoneOffset.UTC)
            }
        }
    }

    companion object {
        private const val FIND_OUTLINES_SQL = """
            SELECT id, title, status, start_at, end_at, content_version, min_serve_version
            FROM exhibitions
            WHERE id < ?
            ORDER BY id DESC
            LIMIT ?
        """
        private const val FIND_STARTING_SQL = """
            SELECT id, title, status, start_at, end_at, content_version, min_serve_version
            FROM exhibitions
            WHERE status = 'PUBLISHED' AND start_at > ? AND start_at <= ?
            ORDER BY start_at, id
        """
        private const val FIND_WITH_SECTIONS_SQL = """
            SELECT exhibition.id, exhibition.title, exhibition.status, exhibition.start_at, exhibition.end_at,
                   exhibition.content_version, exhibition.min_serve_version,
                   section.id AS section_id, section.type AS section_type, section.selection_type,
                   section.title AS section_title, section.sort_order AS section_sort_order,
                   section.status AS section_status, section.start_at AS section_start_at, section.end_at AS section_end_at,
                   placement.product_id
            FROM exhibitions exhibition
            LEFT JOIN exhibition_sections section ON section.exhibition_id = exhibition.id
            LEFT JOIN exhibition_section_products placement ON placement.section_id = section.id
            WHERE exhibition.id = ?
            ORDER BY section.sort_order, section.id, placement.sort_order, placement.id
        """
    }
}
