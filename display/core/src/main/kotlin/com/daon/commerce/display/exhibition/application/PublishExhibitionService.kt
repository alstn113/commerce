package com.daon.commerce.display.exhibition.application

import com.daon.commerce.display.exhibition.application.dto.ExhibitionVersionResult
import com.daon.commerce.display.exhibition.application.dto.PublishExhibitionCommand
import com.daon.commerce.display.exhibition.application.exception.ExhibitionNotFoundException
import com.daon.commerce.display.exhibition.application.exception.ExhibitionNotPublishableException
import com.daon.commerce.display.exhibition.application.exception.ExhibitionVersionConflictException
import com.daon.commerce.display.exhibition.application.port.ExhibitionAssemblyPort
import com.daon.commerce.display.exhibition.application.port.ExhibitionRepository
import com.daon.commerce.display.exhibition.domain.DisplayStatus
import com.daon.commerce.display.exhibition.domain.Exhibition
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class PublishExhibitionService(
    private val exhibitionRepository: ExhibitionRepository,
    private val exhibitionAssemblyPort: ExhibitionAssemblyPort,
    private val exhibitionWriteHandler: ExhibitionWriteHandler,
    private val clock: Clock,
) {
    operator fun invoke(command: PublishExhibitionCommand): ExhibitionVersionResult {
        val exhibition = exhibitionWriteHandler.guarded { exhibitionRepository.find(command.exhibitionId) }
            ?: throw ExhibitionNotFoundException(command.exhibitionId)
        requirePublishable(exhibition, command)
        val checked = exhibitionAssemblyPort.check(exhibition)
        if (checked.cardCount == 0) {
            throw ExhibitionNotPublishableException("exhibition ${exhibition.id} has no servable product")
        }
        val newVersion = exhibitionWriteHandler.inTransactionOrNull {
            exhibitionRepository.publish(command.exhibitionId, command.expectedVersion)
        } ?: throw conflictOf(command)
        checked.storeCommitted(newVersion)
        return ExhibitionVersionResult(newVersion)
    }

    private fun requirePublishable(exhibition: Exhibition, command: PublishExhibitionCommand) {
        if (exhibition.version != command.expectedVersion) {
            throw ExhibitionVersionConflictException("exhibition ${exhibition.id} is at ${exhibition.version}")
        }
        if (exhibition.status == DisplayStatus.PUBLISHED) {
            throw ExhibitionNotPublishableException("exhibition ${exhibition.id} is already published")
        }
        if (!exhibition.endAt.isAfter(clock.instant())) {
            throw ExhibitionNotPublishableException("exhibition ${exhibition.id} has ended")
        }
    }

    private fun conflictOf(command: PublishExhibitionCommand): RuntimeException {
        val current = exhibitionWriteHandler.guarded { exhibitionRepository.find(command.exhibitionId) }
            ?: return ExhibitionNotFoundException(command.exhibitionId)
        if (current.version != command.expectedVersion) {
            return ExhibitionVersionConflictException("exhibition ${current.id} is at ${current.version}")
        }
        if (!current.endAt.isAfter(clock.instant())) {
            return ExhibitionNotPublishableException("exhibition ${current.id} has ended")
        }
        return ExhibitionNotPublishableException("exhibition ${current.id} is ${current.status}")
    }
}
