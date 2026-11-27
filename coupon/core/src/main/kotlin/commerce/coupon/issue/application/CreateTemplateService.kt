package commerce.coupon.issue.application

import commerce.coupon.common.application.port.FirstComeGate
import commerce.coupon.common.application.port.TemplateRepository
import commerce.coupon.common.domain.DiscountPolicy
import commerce.coupon.firstcome.application.RepublishFirstComeService
import commerce.coupon.issue.application.dto.CreateTemplateCommand
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class CreateTemplateService(private val templates: TemplateRepository, private val gate: FirstComeGate, private val clock: java.time.Clock) {
    @Transactional
    operator fun invoke(c: CreateTemplateCommand): Long {
        require(c.maxIssueCount > 0) { "maxIssueCount" }
        require(c.validDays > 0) { "validDays" }
        val id = templates.create(c.name, DiscountPolicy(c.discountType, c.discountValue, c.maxDiscount, c.minOrderAmount), c.maxIssueCount, c.validDays, c.firstCome, clock.instant(), c.firstCome && c.waitingRoom)
        // 선착순이면 응모 판정용 한도를 Redis에 엽니다(유효기간 + 하루 뒤 키가 사라짐). DB 커밋 뒤에: 롤백되면 열리지 않게.
        // 여기서 열기가 실패해도 복구 배치가 DB 기준으로 다시 엽니다(RepublishFirstComeService).
        if (c.firstCome) {
            val until = clock.instant().plus(java.time.Duration.ofDays(c.validDays + 1L))
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(object : org.springframework.transaction.support.TransactionSynchronization {
                override fun afterCommit() = gate.open(id, c.maxIssueCount, until, waitingRoom = c.waitingRoom)
            })
        }
        return id
    }
}
