package com.daon.commerce.display.exhibition.infra.persistence.repository

import com.daon.commerce.display.exhibition.infra.persistence.entity.ExhibitionPageEntity
import org.springframework.data.jpa.repository.JpaRepository

interface ExhibitionPageJpaRepository : JpaRepository<ExhibitionPageEntity, Long>
