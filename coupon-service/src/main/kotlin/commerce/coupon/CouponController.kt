package commerce.coupon

import org.springframework.dao.DuplicateKeyException
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

data class IssueRequest(val userId: Long)

@RestController
class CouponController(private val issues: IssueService, private val usages: UsageService) {

    @PostMapping("/coupon-templates")
    fun createTemplate(@RequestBody req: TemplateRequest) = mapOf("templateId" to issues.createTemplate(req))

    @PostMapping("/coupon-templates/{templateId}/issue")
    fun issue(@PathVariable templateId: Long, @RequestBody req: IssueRequest) =
        respond { issues.issue(templateId, req.userId) }

    @GetMapping("/users/{userId}/coupons")
    fun coupons(@PathVariable userId: Long) = issues.coupons(userId)

    // ---- 내부 API (주문 서비스 → 쿠폰 서비스), 51 §3 ----

    @PostMapping("/internal/coupons/{userCouponId}/reserve")
    fun reserve(@PathVariable userCouponId: Long, @RequestBody req: ReserveRequest) =
        respond { usages.reserve(userCouponId, req) }

    @PostMapping("/internal/usages/{usageId}/confirm")
    fun confirm(@PathVariable usageId: String, @RequestBody req: ConfirmRequest) = respond { usages.confirm(usageId, req) }

    @PostMapping("/internal/usages/{usageId}/release")
    fun release(@PathVariable usageId: String, @RequestBody req: ReleaseRequest) = respond { usages.release(usageId, req) }

    @PostMapping("/internal/usages/{usageId}/restore")
    fun restore(@PathVariable usageId: String, @RequestBody req: RestoreRequest) = respond { usages.restore(usageId, req) }

    @GetMapping("/internal/usages")
    fun find(@RequestParam(required = false) usageId: String?, @RequestParam(required = false) paymentAttemptId: String?) =
        respond { usages.find(usageId, paymentAttemptId) }

    /**
     * 같은 사용 건을 두 트랜잭션이 동시에 처음 만들면(예약과 묘비 해제, 같은 발급 두 번) 한쪽이 UNIQUE에 걸려 통째로 롤백됩니다.
     * 한 번 다시 실행하면 이번에는 먼저 커밋된 행을 보고 그 기준으로 답합니다.
     */
    private fun respond(block: () -> Result): ResponseEntity<Map<String, Any?>> {
        val r = try { block() } catch (e: DuplicateKeyException) { block() }
        return ResponseEntity.status(r.status).body(r.body)
    }
}
