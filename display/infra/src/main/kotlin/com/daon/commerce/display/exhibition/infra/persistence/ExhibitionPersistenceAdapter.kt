package com.daon.commerce.display.exhibition.infra.persistence

import com.daon.commerce.display.exhibition.application.port.ExhibitionRepository
import com.daon.commerce.display.exhibition.domain.DisplayStatus
import com.daon.commerce.display.exhibition.domain.Exhibition
import com.daon.commerce.display.exhibition.infra.persistence.entity.ExhibitionPageEntity
import com.daon.commerce.display.exhibition.infra.persistence.repository.ExhibitionPageJpaRepository
import com.daon.commerce.display.exhibition.infra.persistence.repository.ExhibitionQueryRepository
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Component
class ExhibitionPersistenceAdapter(
    private val exhibitionPageJpaRepository: ExhibitionPageJpaRepository,
    private val exhibitionQueryRepository: ExhibitionQueryRepository,
) : ExhibitionRepository {
    @Transactional
    override fun insert(title: String, startAt: Instant, endAt: Instant): Exhibition {
        val saved = exhibitionPageJpaRepository.save(
            ExhibitionPageEntity(
                title = title,
                status = DisplayStatus.DRAFT,
                startAt = startAt,
                endAt = endAt,
            ),
        )
        return Exhibition(
            id = checkNotNull(saved.id),
            title = saved.title,
            status = saved.status,
            startAt = saved.startAt,
            endAt = saved.endAt,
            version = saved.contentVersion,
            minServeVersion = saved.minServeVersion,
            sections = emptyList(),
        )
    }

    override fun find(exhibitionId: Long): Exhibition? {
        return exhibitionQueryRepository.findWithSections(exhibitionId)
    }
}
