package com.daon.commerce.display.exhibition.infra.persistence.repository

import com.daon.commerce.display.exhibition.infra.persistence.entity.ExhibitionItemEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface ExhibitionItemJpaRepository : JpaRepository<ExhibitionItemEntity, Long> {
    @Modifying
    @Query(
        """
        DELETE FROM ExhibitionItemEntity item
        WHERE item.sectionId IN (SELECT section.id FROM ExhibitionSectionEntity section WHERE section.pageId = :pageId)
        """,
    )
    fun deleteByPageId(pageId: Long): Int
}
