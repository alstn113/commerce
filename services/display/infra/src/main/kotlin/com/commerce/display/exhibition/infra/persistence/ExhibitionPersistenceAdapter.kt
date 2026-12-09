package com.commerce.display.exhibition.infra.persistence

import com.commerce.display.exhibition.application.ExhibitionRepository
import com.commerce.display.exhibition.domain.DisplayStatus
import com.commerce.display.exhibition.domain.Exhibition
import com.commerce.display.exhibition.domain.ExhibitionOutline
import com.commerce.display.exhibition.domain.ExhibitionSection
import com.commerce.display.exhibition.infra.persistence.entity.ExhibitionEntity
import com.commerce.display.exhibition.infra.persistence.entity.ExhibitionSectionEntity
import com.commerce.display.exhibition.infra.persistence.entity.ExhibitionSectionProductEntity
import com.commerce.display.exhibition.infra.persistence.repository.ExhibitionJpaRepository
import com.commerce.display.exhibition.infra.persistence.repository.ExhibitionQueryRepository
import com.commerce.display.exhibition.infra.persistence.repository.ExhibitionSectionJpaRepository
import com.commerce.display.exhibition.infra.persistence.repository.ExhibitionSectionProductJpaRepository
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Component
class ExhibitionPersistenceAdapter(
    private val exhibitionJpaRepository: ExhibitionJpaRepository,
    private val exhibitionSectionJpaRepository: ExhibitionSectionJpaRepository,
    private val exhibitionQueryRepository: ExhibitionQueryRepository,
    private val exhibitionSectionProductJpaRepository: ExhibitionSectionProductJpaRepository,
) : ExhibitionRepository {
    @Transactional
    override fun insert(title: String, startAt: Instant, endAt: Instant): Exhibition {
        val saved = exhibitionJpaRepository.save(
            ExhibitionEntity(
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
        return exhibitionJpaRepository.bumpVersion(exhibitionId, expectedVersion) == 1
    }

    @Transactional
    override fun overwrite(replacement: Exhibition, minServeVersion: Long) {
        exhibitionJpaRepository.overwriteHead(
            id = replacement.id,
            title = replacement.title,
            startAt = replacement.startAt,
            endAt = replacement.endAt,
            minServeVersion = minServeVersion,
        )
        exhibitionSectionProductJpaRepository.deleteByExhibitionId(replacement.id)
        exhibitionSectionJpaRepository.deleteByExhibitionId(replacement.id)
        replacement.sections.forEach { section -> insertSection(replacement.id, section) }
    }

    @Transactional
    override fun publish(exhibitionId: Long, expectedVersion: Long): Long? {
        val newVersion = expectedVersion + 1
        val updated = exhibitionJpaRepository.publish(
            id = exhibitionId,
            expectedVersion = expectedVersion,
            newVersion = newVersion,
        )
        return if (updated == 1) newVersion else null
    }

    @Transactional
    override fun suspend(exhibitionId: Long): Long? {
        if (exhibitionJpaRepository.suspend(exhibitionId) == 0) {
            return null
        }
        return exhibitionJpaRepository.findContentVersion(exhibitionId)
    }

    @Transactional
    override fun deleteDraft(exhibitionId: Long, expectedVersion: Long): Boolean {
        val deleted = exhibitionJpaRepository.deleteDraft(exhibitionId, expectedVersion, DisplayStatus.DRAFT)
        if (deleted == 0) {
            return false
        }
        exhibitionSectionProductJpaRepository.deleteByExhibitionId(exhibitionId)
        exhibitionSectionJpaRepository.deleteByExhibitionId(exhibitionId)
        return true
    }

    private fun insertSection(exhibitionId: Long, section: ExhibitionSection) {
        val saved = exhibitionSectionJpaRepository.save(
            ExhibitionSectionEntity(
                exhibitionId = exhibitionId,
                type = section.type,
                selectionType = section.selectionType,
                title = section.title,
                sortOrder = section.sortOrder,
                status = section.status,
                startAt = section.startAt,
                endAt = section.endAt,
            ),
        )
        exhibitionSectionProductJpaRepository.saveAll(
            section.productIds.mapIndexed { position, productId ->
                ExhibitionSectionProductEntity(
                    sectionId = checkNotNull(saved.id),
                    productId = productId,
                    sortOrder = position,
                )
            },
        )
    }
}
