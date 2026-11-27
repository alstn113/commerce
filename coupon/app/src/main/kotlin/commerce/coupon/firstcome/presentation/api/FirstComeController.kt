package commerce.coupon.firstcome.presentation.api

import commerce.coupon.common.presentation.api.retryOnDuplicateKey
import commerce.coupon.firstcome.application.EnterFirstComeService
import commerce.coupon.firstcome.application.GetFirstComeEntryService
import commerce.coupon.firstcome.application.GetWaitingRoomPositionService
import commerce.coupon.firstcome.application.JoinWaitingRoomService
import commerce.coupon.firstcome.application.dto.EnterFirstComeCommand
import commerce.coupon.firstcome.application.dto.FirstComeEntryQuery
import commerce.coupon.firstcome.application.dto.JoinWaitingRoomCommand
import commerce.coupon.firstcome.application.dto.WaitingRoomPositionQuery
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
    private val enterFirstComeService: EnterFirstComeService,
    private val getFirstComeEntryService: GetFirstComeEntryService,
    private val joinWaitingRoomService: JoinWaitingRoomService,
    private val getWaitingRoomPositionService: GetWaitingRoomPositionService,
) {
    @PostMapping("/coupon-templates/{templateId}/entries")
    fun enter(
        @RequestHeader(USER_ID_HEADER) userId: Long,
        @PathVariable templateId: Long,
    ): ResponseEntity<StatusResponse> {
        val command = EnterFirstComeCommand(templateId = templateId, userId = userId)
        retryOnDuplicateKey { enterFirstComeService(command) }
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(StatusResponse("ACCEPTED"))
    }

    @GetMapping("/coupon-templates/{templateId}/entries/me")
    fun entry(
        @RequestHeader(USER_ID_HEADER) userId: Long,
        @PathVariable templateId: Long,
    ): Any {
        val query = FirstComeEntryQuery(templateId = templateId, userId = userId)
        val entry = retryOnDuplicateKey { getFirstComeEntryService(query) } ?: return StatusResponse("NONE")
        return FirstComeEntryResponse.from(entry)
    }

    @PostMapping("/coupon-templates/{templateId}/queue")
    fun join(
        @RequestHeader(USER_ID_HEADER) userId: Long,
        @PathVariable templateId: Long,
    ): WaitingRoomResponse {
        val command = JoinWaitingRoomCommand(templateId = templateId, userId = userId)
        val result = retryOnDuplicateKey { joinWaitingRoomService(command) }
        return WaitingRoomResponse.from(result)
    }

    @GetMapping("/coupon-templates/{templateId}/queue/me")
    fun position(
        @RequestHeader(USER_ID_HEADER) userId: Long,
        @PathVariable templateId: Long,
    ): WaitingRoomResponse {
        val query = WaitingRoomPositionQuery(templateId = templateId, userId = userId)
        val result = retryOnDuplicateKey { getWaitingRoomPositionService(query) }
        return WaitingRoomResponse.from(result)
    }

    companion object {
        private const val USER_ID_HEADER = "X-User-Id"
    }
}
