package com.daon.commerce.coupon.firstcome.application

import com.daon.commerce.coupon.common.application.dto.FirstComeEvent
import com.daon.commerce.coupon.common.application.port.TemplateRepository
import com.daon.commerce.coupon.firstcome.application.port.WaitingRoomPort
import com.daon.commerce.coupon.firstcome.domain.WaitingRoomPolicy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class AdmitWaitingRoomService(
    private val waitingRoomPort: WaitingRoomPort,
    private val templateRepository: TemplateRepository,
    private val waitingRoomPolicy: WaitingRoomPolicy,
    private val clock: Clock,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    operator fun invoke(): Int {
        val now = clock.instant()
        return templateRepository
            .openFirstComeEvents(now)
            .filter { event -> event.waitingRoom }
            .sumOf { event -> admit(event) }
    }

    private fun admit(event: FirstComeEvent): Int {
        try {
            return waitingRoomPort.admit(
                templateId = event.templateId,
                maxAdmitCount = waitingRoomPolicy.admitPerSecond,
                passFor = waitingRoomPolicy.passFor,
            )
        } catch (exception: Exception) {
            log.warn("admit {} failed: {}", event.templateId, exception.message)
            return 0
        }
    }
}
