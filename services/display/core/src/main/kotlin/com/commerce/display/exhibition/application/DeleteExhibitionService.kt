package com.commerce.display.exhibition.application

import com.commerce.display.exhibition.application.dto.DeleteExhibitionCommand
import com.commerce.display.exhibition.application.exception.ExhibitionNotDeletableException
import com.commerce.display.exhibition.application.exception.ExhibitionNotFoundException
import org.springframework.stereotype.Service

@Service
class DeleteExhibitionService(
    private val exhibitionRepository: ExhibitionRepository,
    private val exhibitionWriteHandler: ExhibitionWriteHandler,
) {
    operator fun invoke(command: DeleteExhibitionCommand) {
        exhibitionWriteHandler.inTransaction {
            if (!exhibitionRepository.deleteDraft(command.exhibitionId, command.expectedVersion)) {
                if (exhibitionRepository.find(command.exhibitionId) == null) {
                    throw ExhibitionNotFoundException(command.exhibitionId)
                }
                throw ExhibitionNotDeletableException(
                    "exhibition ${command.exhibitionId} is not a draft at ${command.expectedVersion}",
                )
            }
        }
    }
}
