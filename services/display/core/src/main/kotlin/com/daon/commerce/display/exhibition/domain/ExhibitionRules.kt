package com.daon.commerce.display.exhibition.domain

import java.time.Instant

object ExhibitionRules {
    fun violationOf(
        title: String,
        startAt: Instant,
        endAt: Instant,
        sections: List<ExhibitionSection>,
    ): String? {
        return titleViolation(title)
            ?: windowViolation(startAt, endAt)
            ?: sectionCountViolation(sections)
            ?: sections.firstNotNullOfOrNull { section -> sectionViolation(section, startAt, endAt) }
            ?: productCountViolation(sections)
    }

    private fun titleViolation(title: String): String? {
        if (title.isBlank() || title.length > ExhibitionLimits.MAX_TITLE_LENGTH) {
            return "제목은 1자 이상 ${ExhibitionLimits.MAX_TITLE_LENGTH}자 이하여야 합니다"
        }
        return null
    }

    private fun windowViolation(startAt: Instant, endAt: Instant): String? {
        if (!startAt.isBefore(endAt)) {
            return "시작 시각은 종료 시각보다 앞서야 합니다"
        }
        return null
    }

    private fun sectionCountViolation(sections: List<ExhibitionSection>): String? {
        if (sections.size > ExhibitionLimits.MAX_SECTIONS) {
            return "구좌는 ${ExhibitionLimits.MAX_SECTIONS}개까지입니다"
        }
        return null
    }

    private fun sectionViolation(section: ExhibitionSection, startAt: Instant, endAt: Instant): String? {
        return titleViolation(section.title)
            ?: sectionWindowViolation(section, startAt, endAt)
            ?: sectionProductViolation(section)
    }

    private fun sectionWindowViolation(section: ExhibitionSection, startAt: Instant, endAt: Instant): String? {
        if (!section.startAt.isBefore(section.endAt)) {
            return "구좌의 시작 시각은 종료 시각보다 앞서야 합니다"
        }
        if (section.startAt.isBefore(startAt) || section.endAt.isAfter(endAt)) {
            return "구좌의 노출 기간은 지면의 노출 기간 안에 있어야 합니다"
        }
        return null
    }

    private fun sectionProductViolation(section: ExhibitionSection): String? {
        if (section.sortOrder < 0) {
            return "구좌 순서는 0 이상이어야 합니다"
        }
        if (section.productIds.size > ExhibitionLimits.MAX_PRODUCTS_PER_SECTION) {
            return "구좌당 상품은 ${ExhibitionLimits.MAX_PRODUCTS_PER_SECTION}개까지입니다"
        }
        if (section.productIds.any { productId -> productId <= 0 }) {
            return "상품 번호는 양수여야 합니다"
        }
        if (section.productIds.distinct().size != section.productIds.size) {
            return "한 구좌에 같은 상품을 두 번 넣을 수 없습니다"
        }
        return null
    }

    private fun productCountViolation(sections: List<ExhibitionSection>): String? {
        if (sections.sumOf { section -> section.productIds.size } > ExhibitionLimits.MAX_PRODUCTS_PER_EXHIBITION) {
            return "지면의 상품은 ${ExhibitionLimits.MAX_PRODUCTS_PER_EXHIBITION}개까지입니다"
        }
        return null
    }
}
