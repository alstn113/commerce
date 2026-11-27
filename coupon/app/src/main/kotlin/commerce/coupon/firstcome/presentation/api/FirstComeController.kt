package commerce.coupon.firstcome.presentation.api

import commerce.coupon.common.presentation.api.retryOnDuplicateKey
import commerce.coupon.firstcome.application.EnterFirstComeService
import commerce.coupon.firstcome.application.GetFirstComeEntryService
import commerce.coupon.firstcome.application.WaitingRoomService
import commerce.coupon.firstcome.presentation.api.dto.FirstComeEntryResponse
import commerce.coupon.firstcome.presentation.api.dto.StatusResponse
import commerce.coupon.firstcome.presentation.api.dto.WaitingRoomResponse
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RestController

@RestController
class FirstComeController(
    private val enterFirstCome: EnterFirstComeService,
    private val getFirstComeEntry: GetFirstComeEntryService,
    private val waitingRoom: WaitingRoomService,
) {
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
}
