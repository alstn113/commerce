package com.daon.commerce.display.exhibition.application

import com.daon.commerce.display.exhibition.application.dto.AdminExhibitionResult
import com.daon.commerce.display.exhibition.application.dto.GetAdminExhibitionQuery
import com.daon.commerce.display.exhibition.application.exception.ExhibitionNotFoundException
import com.daon.commerce.display.exhibition.application.port.ExhibitionRepository
import org.springframework.stereotype.Service

@Service
class GetAdminExhibitionService(private val exhibitionRepository: ExhibitionRepository) {
    operator fun invoke(query: GetAdminExhibitionQuery): AdminExhibitionResult {
        val exhibition = exhibitionRepository.find(query.exhibitionId)
            ?: throw ExhibitionNotFoundException(query.exhibitionId)
        return AdminExhibitionResult.from(exhibition)
    }
}
