package commerce.coupon.presentation.api

import commerce.coupon.application.ConfirmUsageService
import commerce.coupon.application.CreateTemplateService
import commerce.coupon.application.EnterFirstComeService
import commerce.coupon.application.FindUsagesService
import commerce.coupon.application.GetFirstComeEntryService
import commerce.coupon.application.GetUserCouponsService
import commerce.coupon.application.IssueCouponService
import commerce.coupon.application.ReleaseUsageService
import commerce.coupon.application.ReserveCouponService
import commerce.coupon.application.RestoreUsageService
import commerce.coupon.application.WaitingRoomService
import commerce.coupon.application.dto.UsageCommandResult
import commerce.coupon.presentation.api.dto.ConfirmUsageRequest
import commerce.coupon.presentation.api.dto.CreateTemplateRequest
import commerce.coupon.presentation.api.dto.FirstComeEntryResponse
import commerce.coupon.presentation.api.dto.IssuedCouponResponse
import commerce.coupon.presentation.api.dto.IssueCouponRequest
import commerce.coupon.presentation.api.dto.ReleaseUsageRequest
import commerce.coupon.presentation.api.dto.ReserveCouponRequest
import commerce.coupon.presentation.api.dto.RestoreUsageRequest
import commerce.coupon.presentation.api.dto.StatusResponse
import commerce.coupon.presentation.api.dto.TemplateResponse
import commerce.coupon.presentation.api.dto.UsageCommandResponse
import commerce.coupon.presentation.api.dto.UsagesResponse
import commerce.coupon.presentation.api.dto.UserCouponResponse
import commerce.coupon.presentation.api.dto.WaitingRoomResponse
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
class CouponController(
    private val createTemplate: CreateTemplateService,
    private val issueCoupon: IssueCouponService,
    private val getUserCoupons: GetUserCouponsService,
    private val reserveCoupon: ReserveCouponService,
    private val confirmUsage: ConfirmUsageService,
    private val releaseUsage: ReleaseUsageService,
    private val restoreUsage: RestoreUsageService,
    private val findUsages: FindUsagesService,
    private val enterFirstCome: EnterFirstComeService,
    private val getFirstComeEntry: GetFirstComeEntryService,
    private val waitingRoom: WaitingRoomService,
) {
    @PostMapping("/coupon-templates")
    fun createTemplate(@RequestBody req: CreateTemplateRequest) = TemplateResponse(createTemplate(req.toCommand()))

    @PostMapping("/coupon-templates/{templateId}/issue")
    fun issue(@PathVariable templateId: Long, @RequestBody req: IssueCouponRequest) =
        IssuedCouponResponse.from(retryOnDuplicateKey { issueCoupon(templateId, req.userId) })

    /** 선착순 응모: 202 접수(발급은 큐에서), 409 매진·이미 응모, 503 판정·큐 장애. 결과는 아래 조회로. */
    // 사용자 ID는 게이트웨이가 인증한 뒤 넣는 헤더에서만(본문·경로의 ID는 남의 명의로 응모·조회할 수 있음)
    @PostMapping("/coupon-templates/{templateId}/entries")
    fun enter(@RequestHeader("X-User-Id") userId: Long, @PathVariable templateId: Long): ResponseEntity<StatusResponse> {
        retryOnDuplicateKey { enterFirstCome(templateId, userId) }
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(StatusResponse("ACCEPTED"))
    }

    @GetMapping("/coupon-templates/{templateId}/entries/me")
    fun entry(@RequestHeader("X-User-Id") userId: Long, @PathVariable templateId: Long): Any {
        val entry = retryOnDuplicateKey { getFirstComeEntry(templateId, userId) } ?: return StatusResponse("NONE")
        return FirstComeEntryResponse.from(entry)
    }

    /** 대기열(로드맵 3단계): 줄 서기 → 순번·다시 물을 간격 → 입장(ADMITTED)되면 60초 안에 위 응모. 404 대기열 없는 이벤트, 409 매진. */
    @PostMapping("/coupon-templates/{templateId}/queue")
    fun join(@RequestHeader("X-User-Id") userId: Long, @PathVariable templateId: Long) =
        WaitingRoomResponse.from(retryOnDuplicateKey { waitingRoom(templateId, userId, join = true) })

    @GetMapping("/coupon-templates/{templateId}/queue/me")
    fun position(@RequestHeader("X-User-Id") userId: Long, @PathVariable templateId: Long) =
        WaitingRoomResponse.from(retryOnDuplicateKey { waitingRoom(templateId, userId, join = false) })

    @GetMapping("/users/{userId}/coupons")
    fun coupons(@PathVariable userId: Long) = getUserCoupons(userId).map { UserCouponResponse.from(it) }

    // ---- 내부 API (주문 서비스 → 쿠폰 서비스), 51 §3 ----

    @PostMapping("/internal/coupons/{userCouponId}/reserve")
    fun reserve(@PathVariable userCouponId: Long, @RequestBody req: ReserveCouponRequest) = respond { reserveCoupon(userCouponId, req.toCommand()) }

    @PostMapping("/internal/usages/{usageId}/confirm")
    fun confirm(@PathVariable usageId: String, @RequestBody req: ConfirmUsageRequest) = respond { confirmUsage(usageId, req.toCommand()) }

    @PostMapping("/internal/usages/{usageId}/release")
    fun release(@PathVariable usageId: String, @RequestBody req: ReleaseUsageRequest) = respond { releaseUsage(usageId, req.toCommand()) }

    @PostMapping("/internal/usages/{usageId}/restore")
    fun restore(@PathVariable usageId: String, @RequestBody req: RestoreUsageRequest) = respond { restoreUsage(usageId, req.toCommand()) }

    @GetMapping("/internal/usages")
    fun find(@RequestParam(required = false) usageId: String?, @RequestParam(required = false) paymentAttemptId: String?) =
        UsagesResponse.from(retryOnDuplicateKey { findUsages(usageId, paymentAttemptId) })

    /**
     * 같은 사용 건을 두 트랜잭션이 동시에 처음 만들면(예약과 묘비 해제) 한쪽이 UNIQUE에 걸려 통째로 롤백됩니다.
     * 트랜잭션 밖에서 한 번 다시 실행하면 이번에는 먼저 커밋된 행을 보고 그 기준으로 답합니다.
     */
    private fun <T> retryOnDuplicateKey(block: () -> T): T = try { block() } catch (e: DuplicateKeyException) { block() }

    private fun respond(block: () -> UsageCommandResult): ResponseEntity<UsageCommandResponse> {
        val result = retryOnDuplicateKey(block)
        return ResponseEntity.status(httpStatusOf(result.outcome)).body(UsageCommandResponse.from(result))
    }
}
