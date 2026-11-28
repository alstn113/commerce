package com.daon.commerce.display.exhibition.infra.persistence.repository

import com.daon.commerce.display.exhibition.domain.DisplayStatus
import com.daon.commerce.display.exhibition.infra.persistence.entity.ExhibitionPageEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.Instant

interface ExhibitionPageJpaRepository : JpaRepository<ExhibitionPageEntity, Long> {
    @Modifying
    @Query(
        """
        UPDATE ExhibitionPageEntity page
        SET page.contentVersion = page.contentVersion + 1
        WHERE page.id = :id AND page.contentVersion = :expectedVersion
        """,
    )
    fun bumpVersion(id: Long, expectedVersion: Long): Int

    @Modifying
    @Query(
        """
        UPDATE ExhibitionPageEntity page
        SET page.title = :title, page.startAt = :startAt, page.endAt = :endAt, page.minServeVersion = :minServeVersion
        WHERE page.id = :id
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
        """
        UPDATE ExhibitionPageEntity page
        SET page.status = :published, page.contentVersion = :newVersion, page.minServeVersion = :newVersion
        WHERE page.id = :id AND page.contentVersion = :expectedVersion AND page.status IN :publishableStatuses
        """,
    )
    fun publish(
        id: Long,
        expectedVersion: Long,
        newVersion: Long,
        published: DisplayStatus,
        publishableStatuses: Collection<DisplayStatus>,
    ): Int

    @Modifying
    @Query(
        nativeQuery = true,
        value = """
            UPDATE display_pages
            SET status = CASE WHEN status = 'DRAFT' THEN 'DRAFT' ELSE 'SUSPENDED' END,
                content_version = content_version + 1
            WHERE id = :id
        """,
    )
    fun suspend(id: Long): Int

    @Modifying
    @Query(
        """
        DELETE FROM ExhibitionPageEntity page
        WHERE page.id = :id AND page.status = :draft AND page.contentVersion = :expectedVersion
        """,
    )
    fun deleteDraft(id: Long, expectedVersion: Long, draft: DisplayStatus): Int

    @Query("SELECT page.contentVersion FROM ExhibitionPageEntity page WHERE page.id = :id")
    fun findContentVersion(id: Long): Long?
}
