package com.commerce.display.exhibition.infra.persistence.repository

import com.commerce.display.exhibition.domain.DisplayStatus
import com.commerce.display.exhibition.infra.persistence.entity.ExhibitionEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface ExhibitionJpaRepository : JpaRepository<ExhibitionEntity, Long> {
    @Modifying
    @Query(
        """
        UPDATE ExhibitionEntity exhibition
        SET exhibition.contentVersion = exhibition.contentVersion + 1
        WHERE exhibition.id = :id AND exhibition.contentVersion = :expectedVersion
        """,
    )
    fun bumpVersion(id: Long, expectedVersion: Long): Int

    @Modifying
    @Query(
        """
        UPDATE ExhibitionEntity exhibition
        SET exhibition.title = :title, exhibition.startAt = :startAt, exhibition.endAt = :endAt,
            exhibition.minServeVersion = :minServeVersion
        WHERE exhibition.id = :id
        """,
    )
    fun overwriteHead(
        id: Long,
        title: String,
        startAt: Instant,
        endAt: Instant,
        minServeVersion: Long,
    ): Int

    @Modifying
    @Query(
        nativeQuery = true,
        value = """
            UPDATE exhibitions
            SET status = 'PUBLISHED', content_version = :newVersion, min_serve_version = :newVersion
            WHERE id = :id AND content_version = :expectedVersion AND status IN ('DRAFT', 'SUSPENDED')
              AND end_at > NOW(6)
        """,
    )
    fun publish(id: Long, expectedVersion: Long, newVersion: Long): Int

    @Modifying
    @Query(
        nativeQuery = true,
        value = """
            UPDATE exhibitions
            SET status = CASE WHEN status = 'DRAFT' THEN 'DRAFT' ELSE 'SUSPENDED' END,
                content_version = content_version + 1
            WHERE id = :id
        """,
    )
    fun suspend(id: Long): Int

    @Modifying
    @Query(
        """
        DELETE FROM ExhibitionEntity exhibition
        WHERE exhibition.id = :id AND exhibition.status = :draft AND exhibition.contentVersion = :expectedVersion
        """,
    )
    fun deleteDraft(id: Long, expectedVersion: Long, draft: DisplayStatus): Int

    @Query("SELECT exhibition.contentVersion FROM ExhibitionEntity exhibition WHERE exhibition.id = :id")
    fun findContentVersion(id: Long): Long?
}
