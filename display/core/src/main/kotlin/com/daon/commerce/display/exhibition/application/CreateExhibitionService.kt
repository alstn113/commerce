package com.daon.commerce.display.exhibition.application

import com.daon.commerce.display.exhibition.application.dto.CreateExhibitionCommand
import com.daon.commerce.display.exhibition.application.dto.CreatedExhibitionResult
import com.daon.commerce.display.exhibition.application.exception.InvalidExhibitionException
import com.daon.commerce.display.exhibition.application.port.ExhibitionRepository
import com.daon.commerce.display.exhibition.domain.ExhibitionRules
import org.springframework.stereotype.Service

@Service
class CreateExhibitionService(private val exhibitionRepository: ExhibitionRepository) {
    operator fun invoke(command: CreateExhibitionCommand): CreatedExhibitionResult {
        val violation = ExhibitionRules.violationOf(
            title = command.title,
            startAt = command.startAt,
            endAt = command.endAt,
            sections = emptyList(),
        )
        if (violation != null) {
            throw InvalidExhibitionException(violation)
        }
        val created = exhibitionRepository.insert(
            title = command.title,
            startAt = command.startAt,
            endAt = command.endAt,
        )
        return CreatedExhibitionResult(exhibitionId = created.id, version = created.version)
    }
}
