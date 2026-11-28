package com.daon.commerce.display.exhibition.infra.persistence

import com.daon.commerce.display.exhibition.application.port.ExhibitionRepository
import com.daon.commerce.display.exhibition.domain.DisplayStatus
import com.daon.commerce.display.exhibition.domain.Exhibition
import com.daon.commerce.display.exhibition.domain.ExhibitionOutline
import com.daon.commerce.display.exhibition.domain.ExhibitionSection
import com.daon.commerce.display.exhibition.infra.persistence.entity.ExhibitionItemEntity
import com.daon.commerce.display.exhibition.infra.persistence.entity.ExhibitionPageEntity
import com.daon.commerce.display.exhibition.infra.persistence.entity.ExhibitionSectionEntity
import com.daon.commerce.display.exhibition.infra.persistence.repository.ExhibitionItemJpaRepository
import com.daon.commerce.display.exhibition.infra.persistence.repository.ExhibitionPageJpaRepository
import com.daon.commerce.display.exhibition.infra.persistence.repository.ExhibitionQueryRepository
import com.daon.commerce.display.exhibition.infra.persistence.repository.ExhibitionSectionJpaRepository
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Component
class ExhibitionPersistenceAdapter(
    private val exhibitionPageJpaRepository: ExhibitionPageJpaRepository,
    private val exhibitionSectionJpaRepository: ExhibitionSectionJpaRepository,
    private val exhibitionItemJpaRepository: ExhibitionItemJpaRepository,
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

    override fun findOutlines(before: Long?, size: Int): List<ExhibitionOutline> {
        return exhibitionQueryRepository.findOutlines(before, size)
    }

    override fun findPublishedStartingBetween(from: Instant, to: Instant): List<ExhibitionOutline> {
        return exhibitionQueryRepository.findPublishedStartingBetween(from, to)
    }

    @Transactional
    override fun bumpVersion(exhibitionId: Long, expectedVersion: Long): Boolean {
        return exhibitionPageJpaRepository.bumpVersion(exhibitionId, expectedVersion) == 1
    }

    @Transactional
    override fun overwrite(replacement: Exhibition, minServeVersion: Long) {
        exhibitionPageJpaRepository.overwriteHead(
            id = replacement.id,
            title = replacement.title,
            startAt = replacement.startAt,
            endAt = replacement.endAt,
            minServeVersion = minServeVersion,
        )
        exhibitionItemJpaRepository.deleteByPageId(replacement.id)
        exhibitionSectionJpaRepository.deleteByPageId(replacement.id)
        replacement.sections.forEach { section -> insertSection(replacement.id, section) }
    }

    @Transactional
    override fun publish(exhibitionId: Long, expectedVersion: Long): Long? {
        val newVersion = expectedVersion + 1
        val updated = exhibitionPageJpaRepository.publish(
            id = exhibitionId,
            expectedVersion = expectedVersion,
            newVersion = newVersion,
            published = DisplayStatus.PUBLISHED,
            publishableStatuses = listOf(DisplayStatus.DRAFT, DisplayStatus.SUSPENDED),
        )
        return if (updated == 1) newVersion else null
    }

    @Transactional
    override fun suspend(exhibitionId: Long): Long? {
        if (exhibitionPageJpaRepository.suspend(exhibitionId) == 0) {
            return null
        }
        return exhibitionPageJpaRepository.findContentVersion(exhibitionId)
    }

    @Transactional
    override fun deleteDraft(exhibitionId: Long, expectedVersion: Long): Boolean {
        val deleted = exhibitionPageJpaRepository.deleteDraft(exhibitionId, expectedVersion, DisplayStatus.DRAFT)
        if (deleted == 0) {
            return false
        }
        exhibitionItemJpaRepository.deleteByPageId(exhibitionId)
        exhibitionSectionJpaRepository.deleteByPageId(exhibitionId)
        return true
    }

    private fun insertSection(pageId: Long, section: ExhibitionSection) {
        val saved = exhibitionSectionJpaRepository.save(
            ExhibitionSectionEntity(
                pageId = pageId,
                type = section.type,
                selectionType = section.selectionType,
                title = section.title,
                sortOrder = section.sortOrder,
                status = section.status,
                startAt = section.startAt,
                endAt = section.endAt,
            ),
        )
        exhibitionItemJpaRepository.saveAll(
            section.productIds.mapIndexed { position, productId ->
                ExhibitionItemEntity(sectionId = checkNotNull(saved.id), productId = productId, sortOrder = position)
            },
        )
    }
}
