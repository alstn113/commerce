package com.commerce.display.exhibition.infra.persistence.repository

import com.commerce.display.exhibition.infra.persistence.entity.ExhibitionSectionEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface ExhibitionSectionJpaRepository : JpaRepository<ExhibitionSectionEntity, Long> {
    @Modifying
    @Query("DELETE FROM ExhibitionSectionEntity section WHERE section.exhibitionId = :exhibitionId")
    fun deleteByExhibitionId(exhibitionId: Long): Int
}
