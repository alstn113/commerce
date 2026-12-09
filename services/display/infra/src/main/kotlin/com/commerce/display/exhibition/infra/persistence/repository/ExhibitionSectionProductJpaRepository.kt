package com.commerce.display.exhibition.infra.persistence.repository

import com.commerce.display.exhibition.infra.persistence.entity.ExhibitionSectionProductEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface ExhibitionSectionProductJpaRepository : JpaRepository<ExhibitionSectionProductEntity, Long> {
    @Modifying
    @Query(
        """
        DELETE FROM ExhibitionSectionProductEntity placement
        WHERE placement.sectionId IN (
            SELECT section.id FROM ExhibitionSectionEntity section WHERE section.exhibitionId = :exhibitionId
        )
        """,
    )
    fun deleteByExhibitionId(exhibitionId: Long): Int
}
