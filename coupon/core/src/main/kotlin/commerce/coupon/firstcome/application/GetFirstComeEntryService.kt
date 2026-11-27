package commerce.coupon.firstcome.application

import commerce.coupon.firstcome.application.dto.FirstComeEntryQuery
import commerce.coupon.firstcome.application.dto.FirstComeResult
import commerce.coupon.firstcome.application.port.FirstComeEntryRepository
import org.springframework.stereotype.Service

@Service
class GetFirstComeEntryService(private val firstComeEntryRepository: FirstComeEntryRepository) {
    operator fun invoke(query: FirstComeEntryQuery): FirstComeResult? {
        val result =
            firstComeEntryRepository.find(templateId = query.templateId, userId = query.userId) ?: return null
        if (result.status == ACCEPTED) {
            return result.copy(status = PENDING)
        }
        return result
    }

    companion object {
        private const val ACCEPTED = "ACCEPTED"
        private const val PENDING = "PENDING"
    }
}
