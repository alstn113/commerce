package com.commerce.coupon.firstcome.application

import com.commerce.coupon.common.application.TemplateRepository
import com.commerce.coupon.common.application.dto.FirstComeEvent
import com.commerce.coupon.firstcome.domain.WaitingRoomPolicy
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.Clock

@Service
class AdmitWaitingRoomService(
    private val waitingRoomQueue: WaitingRoomQueue,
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
            return waitingRoomQueue.admit(
                templateId = event.templateId,
                maxAdmitCount = waitingRoomPolicy.admitPerSecond,
                passFor = waitingRoomPolicy.passFor,
            )
        } catch (exception: Exception) {
            log.warn("admit {} failed: {}", event.templateId, exception.javaClass.simpleName)
            return 0
        }
    }
}
