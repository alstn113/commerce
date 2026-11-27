package com.daon.commerce.coupon.firstcome.application

import com.daon.commerce.coupon.firstcome.application.dto.FirstComeEntryQuery
import com.daon.commerce.coupon.firstcome.application.dto.FirstComeResult
import com.daon.commerce.coupon.firstcome.application.port.FirstComeEntryRepository
import org.springframework.stereotype.Service

@Service
class GetFirstComeEntryService(private val firstComeEntryRepository: FirstComeEntryRepository) {
    operator fun invoke(query: FirstComeEntryQuery): FirstComeResult? {
        return firstComeEntryRepository.find(templateId = query.templateId, userId = query.userId)
    }
}
