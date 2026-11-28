package com.daon.commerce.display.exhibition.application

import com.daon.commerce.display.exhibition.application.dto.ExhibitionVersionResult
import com.daon.commerce.display.exhibition.application.dto.WithdrawExhibitionCommand
import com.daon.commerce.display.exhibition.application.exception.ExhibitionNotFoundException
import com.daon.commerce.display.exhibition.application.port.ExhibitionRepository
import org.springframework.stereotype.Service

@Service
class WithdrawExhibitionService(
    private val exhibitionRepository: ExhibitionRepository,
    private val exhibitionWriteHandler: ExhibitionWriteHandler,
) {
    operator fun invoke(command: WithdrawExhibitionCommand): ExhibitionVersionResult {
        val version = exhibitionWriteHandler.inTransactionOrNull { exhibitionRepository.suspend(command.exhibitionId) }
            ?: throw ExhibitionNotFoundException(command.exhibitionId)
        return ExhibitionVersionResult(version)
    }
}
