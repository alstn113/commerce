package com.commerce.coupon.firstcome.application

import com.commerce.coupon.common.application.FirstComeGate
import com.commerce.coupon.firstcome.application.dto.FirstComeAvailabilityQuery
import com.commerce.coupon.firstcome.application.exception.FirstComeGateUnavailableException
import org.springframework.stereotype.Service

@Service
class GetFirstComeAvailabilityService(private val firstComeGate: FirstComeGate) {
    operator fun invoke(query: FirstComeAvailabilityQuery): Int? {
        return try {
            firstComeGate.remainingSlots(query.templateId)
        } catch (exception: Exception) {
            throw FirstComeGateUnavailableException(exception)
        }
    }
}
