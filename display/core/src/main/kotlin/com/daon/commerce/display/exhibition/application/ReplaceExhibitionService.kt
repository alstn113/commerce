package com.daon.commerce.display.exhibition.application

import com.daon.commerce.display.exhibition.application.dto.ExhibitionVersionResult
import com.daon.commerce.display.exhibition.application.dto.ReplaceExhibitionCommand
import com.daon.commerce.display.exhibition.application.exception.ExhibitionNotFoundException
import com.daon.commerce.display.exhibition.application.exception.ExhibitionVersionConflictException
import com.daon.commerce.display.exhibition.application.exception.InvalidExhibitionException
import com.daon.commerce.display.exhibition.application.port.ExhibitionAssemblyPort
import com.daon.commerce.display.exhibition.application.port.ExhibitionRepository
import com.daon.commerce.display.exhibition.domain.Exhibition
import com.daon.commerce.display.exhibition.domain.ExhibitionRules
import org.springframework.stereotype.Service

@Service
class ReplaceExhibitionService(
    private val exhibitionRepository: ExhibitionRepository,
    private val exhibitionAssemblyPort: ExhibitionAssemblyPort,
    private val exhibitionWriteHandler: ExhibitionWriteHandler,
) {
    operator fun invoke(command: ReplaceExhibitionCommand): ExhibitionVersionResult {
        val violation = ExhibitionRules.violationOf(
            title = command.title,
            startAt = command.startAt,
            endAt = command.endAt,
            sections = command.sections,
        )
        if (violation != null) {
            throw InvalidExhibitionException(violation)
        }
        val newVersion = exhibitionWriteHandler.inTransaction { replace(command) }
        exhibitionAssemblyPort.refresh(command.exhibitionId, newVersion)
        return ExhibitionVersionResult(newVersion)
    }

    private fun replace(command: ReplaceExhibitionCommand): Long {
        if (!exhibitionRepository.bumpVersion(command.exhibitionId, command.expectedVersion)) {
            if (exhibitionRepository.find(command.exhibitionId) == null) {
                throw ExhibitionNotFoundException(command.exhibitionId)
            }
            throw ExhibitionVersionConflictException(
                "exhibition ${command.exhibitionId} is not at ${command.expectedVersion}",
            )
        }
        val previous = exhibitionRepository.find(command.exhibitionId)
            ?: throw ExhibitionNotFoundException(command.exhibitionId)
        val newVersion = command.expectedVersion + 1
        val replacement = Exhibition(
            id = previous.id,
            title = command.title,
            status = previous.status,
            startAt = command.startAt,
            endAt = command.endAt,
            version = newVersion,
            minServeVersion = previous.minServeVersion,
            sections = command.sections,
        )
        val minServeVersion = if (replacement.narrowsExposureFrom(previous)) newVersion else previous.minServeVersion
        exhibitionRepository.overwrite(replacement, minServeVersion)
        return newVersion
    }
}
