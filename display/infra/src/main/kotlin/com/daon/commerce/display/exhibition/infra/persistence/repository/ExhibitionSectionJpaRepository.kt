package com.daon.commerce.display.exhibition.infra.persistence.repository

import com.daon.commerce.display.exhibition.infra.persistence.entity.ExhibitionSectionEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query

interface ExhibitionSectionJpaRepository : JpaRepository<ExhibitionSectionEntity, Long> {
    @Modifying
    @Query("DELETE FROM ExhibitionSectionEntity section WHERE section.pageId = :pageId")
    fun deleteByPageId(pageId: Long): Int
}
