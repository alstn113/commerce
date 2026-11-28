package com.daon.commerce.display.exhibition.application

import com.daon.commerce.display.exhibition.application.dto.ExhibitionOutlineResult
import com.daon.commerce.display.exhibition.application.dto.ExhibitionPageResult
import com.daon.commerce.display.exhibition.application.dto.ListExhibitionsQuery
import com.daon.commerce.display.exhibition.application.port.ExhibitionRepository
import org.springframework.stereotype.Service

@Service
class ListExhibitionsService(private val exhibitionRepository: ExhibitionRepository) {
    operator fun invoke(query: ListExhibitionsQuery): ExhibitionPageResult {
        val outlines = exhibitionRepository.findOutlines(query.before, query.size)
        val nextBefore = if (outlines.size == query.size) outlines.last().id else null
        return ExhibitionPageResult(
            items = outlines.map { outline -> ExhibitionOutlineResult.from(outline) },
            nextBefore = nextBefore,
        )
    }
}
