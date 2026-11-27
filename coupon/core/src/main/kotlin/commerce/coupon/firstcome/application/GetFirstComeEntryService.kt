package commerce.coupon.firstcome.application

import commerce.coupon.firstcome.application.dto.FirstComeResult
import commerce.coupon.firstcome.application.port.FirstComeEntryRepository
import org.springframework.stereotype.Service

/** 응모 결과 조회: 발급됨 / 거절(한도 초과) / 처리 중(접수됨, 발급 전) / 없음(null). DB만 봅니다. */
@Service
class GetFirstComeEntryService(private val entries: FirstComeEntryRepository) {
    operator fun invoke(templateId: Long, userId: Long): FirstComeResult? {
        val r = entries.find(templateId, userId) ?: return null
        return r.copy(status = if (r.status == "ACCEPTED") "PENDING" else r.status)
    }
}
