package com.commerce.coupon.firstcome.presentation.api

import com.commerce.coupon.common.presentation.api.CurrentUserId
import com.commerce.coupon.config.ApiOnly
import com.commerce.coupon.config.OpenApiConfig
import com.commerce.coupon.firstcome.application.EnterFirstComeService
import com.commerce.coupon.firstcome.application.GetFirstComeEntryService
import com.commerce.coupon.firstcome.application.GetWaitingRoomPositionService
import com.commerce.coupon.firstcome.application.JoinWaitingRoomService
import com.commerce.coupon.firstcome.application.dto.EnterFirstComeCommand
import com.commerce.coupon.firstcome.application.dto.FirstComeEntryQuery
import com.commerce.coupon.firstcome.application.dto.JoinWaitingRoomCommand
import com.commerce.coupon.firstcome.application.dto.WaitingRoomPositionQuery
import com.commerce.coupon.firstcome.presentation.api.dto.FirstComeEntryResponse
import com.commerce.coupon.firstcome.presentation.api.dto.StatusResponse
import com.commerce.coupon.firstcome.presentation.api.dto.WaitingRoomResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@SecurityRequirement(name = OpenApiConfig.USER_JWT)
@ApiOnly
class FirstComeController(
    private val enterFirstComeService: EnterFirstComeService,
    private val getFirstComeEntryService: GetFirstComeEntryService,
    private val joinWaitingRoomService: JoinWaitingRoomService,
    private val getWaitingRoomPositionService: GetWaitingRoomPositionService,
) {
    @Operation(summary = "선착순 쿠폰 응모")
    @ApiResponse(
        responseCode = "202",
        description = "응모를 DB에 접수했다는 뜻이고 발급이 끝난 것은 아닙니다. 본문은 {\"status\":\"ACCEPTED\"}입니다. " +
            "결과는 GET /api/v1/coupon-templates/{templateId}/entries/me로 조회합니다. status가 PENDING이면 " +
            "발급 중이고, ISSUED면 userCouponId에 발급된 쿠폰이 있고, REJECTED면 발급하지 못한 것입니다.",
    )
    @PostMapping("/api/v1/coupon-templates/{templateId}/entries")
    fun enter(@CurrentUserId userId: Long, @PathVariable templateId: Long): ResponseEntity<StatusResponse> {
        val command = EnterFirstComeCommand(templateId = templateId, userId = userId)
        enterFirstComeService(command)
        val response = StatusResponse("ACCEPTED")
        return ResponseEntity
            .status(HttpStatus.ACCEPTED)
            .body(response)
    }

    @Operation(
        summary = "선착순 응모 결과 조회",
        description = "응모하지 않았으면 NONE, 접수만 됐으면 PENDING, 발급됐으면 ISSUED, 발급하지 못했으면 REJECTED입니다.",
    )
    @GetMapping("/api/v1/coupon-templates/{templateId}/entries/me")
    fun entry(@CurrentUserId userId: Long, @PathVariable templateId: Long): ResponseEntity<Any> {
        val query = FirstComeEntryQuery(templateId = templateId, userId = userId)
        val entry = getFirstComeEntryService(query)
        val response = if (entry == null) {
            StatusResponse("NONE")
        } else {
            FirstComeEntryResponse.from(entry)
        }
        return ResponseEntity
            .ok()
            .body(response)
    }

    @Operation(summary = "대기열 입장")
    @PostMapping("/api/v1/coupon-templates/{templateId}/queue")
    fun join(@CurrentUserId userId: Long, @PathVariable templateId: Long): ResponseEntity<WaitingRoomResponse> {
        val command = JoinWaitingRoomCommand(templateId = templateId, userId = userId)
        val result = joinWaitingRoomService(command)
        val response = WaitingRoomResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @Operation(summary = "대기열 순번 조회")
    @GetMapping("/api/v1/coupon-templates/{templateId}/queue/me")
    fun position(@CurrentUserId userId: Long, @PathVariable templateId: Long): ResponseEntity<WaitingRoomResponse> {
        val query = WaitingRoomPositionQuery(templateId = templateId, userId = userId)
        val result = getWaitingRoomPositionService(query)
        val response = WaitingRoomResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }
}
