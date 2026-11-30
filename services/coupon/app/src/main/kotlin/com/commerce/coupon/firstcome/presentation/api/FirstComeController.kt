package com.commerce.coupon.firstcome.presentation.api

import com.commerce.coupon.common.presentation.api.CurrentUserId
import com.commerce.coupon.config.ApiOnly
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
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class FirstComeController(
    private val enterFirstComeService: EnterFirstComeService,
    private val getFirstComeEntryService: GetFirstComeEntryService,
    private val joinWaitingRoomService: JoinWaitingRoomService,
    private val getWaitingRoomPositionService: GetWaitingRoomPositionService,
) {
    @PostMapping("/api/v1/coupon-templates/{templateId}/entries")
    fun enter(@CurrentUserId userId: Long, @PathVariable templateId: Long): ResponseEntity<StatusResponse> {
        val command = EnterFirstComeCommand(templateId = templateId, userId = userId)
        enterFirstComeService(command)
        val response = StatusResponse("ACCEPTED")
        return ResponseEntity
            .status(HttpStatus.ACCEPTED)
            .body(response)
    }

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

    @PostMapping("/api/v1/coupon-templates/{templateId}/queue")
    fun join(@CurrentUserId userId: Long, @PathVariable templateId: Long): ResponseEntity<WaitingRoomResponse> {
        val command = JoinWaitingRoomCommand(templateId = templateId, userId = userId)
        val result = joinWaitingRoomService(command)
        val response = WaitingRoomResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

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
