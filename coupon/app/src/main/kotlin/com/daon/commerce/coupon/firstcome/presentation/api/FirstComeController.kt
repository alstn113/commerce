package com.daon.commerce.coupon.firstcome.presentation.api

import com.daon.commerce.coupon.common.presentation.api.CurrentUserId
import com.daon.commerce.coupon.common.presentation.api.retryOnDuplicateKey
import com.daon.commerce.coupon.config.ApiOnly
import com.daon.commerce.coupon.firstcome.application.EnterFirstComeService
import com.daon.commerce.coupon.firstcome.application.GetFirstComeEntryService
import com.daon.commerce.coupon.firstcome.application.GetWaitingRoomPositionService
import com.daon.commerce.coupon.firstcome.application.JoinWaitingRoomService
import com.daon.commerce.coupon.firstcome.application.dto.EnterFirstComeCommand
import com.daon.commerce.coupon.firstcome.application.dto.FirstComeEntryQuery
import com.daon.commerce.coupon.firstcome.application.dto.JoinWaitingRoomCommand
import com.daon.commerce.coupon.firstcome.application.dto.WaitingRoomPositionQuery
import com.daon.commerce.coupon.firstcome.presentation.api.dto.FirstComeEntryResponse
import com.daon.commerce.coupon.firstcome.presentation.api.dto.StatusResponse
import com.daon.commerce.coupon.firstcome.presentation.api.dto.WaitingRoomResponse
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
    @PostMapping("/coupon-templates/{templateId}/entries")
    fun enter(
        @CurrentUserId userId: Long,
        @PathVariable templateId: Long,
    ): ResponseEntity<StatusResponse> {
        val command = EnterFirstComeCommand(templateId = templateId, userId = userId)
        retryOnDuplicateKey { enterFirstComeService(command) }
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(StatusResponse("ACCEPTED"))
    }

    @GetMapping("/coupon-templates/{templateId}/entries/me")
    fun entry(
        @CurrentUserId userId: Long,
        @PathVariable templateId: Long,
    ): Any {
        val query = FirstComeEntryQuery(templateId = templateId, userId = userId)
        val entry = retryOnDuplicateKey { getFirstComeEntryService(query) } ?: return StatusResponse("NONE")
        return FirstComeEntryResponse.from(entry)
    }

    @PostMapping("/coupon-templates/{templateId}/queue")
    fun join(
        @CurrentUserId userId: Long,
        @PathVariable templateId: Long,
    ): WaitingRoomResponse {
        val command = JoinWaitingRoomCommand(templateId = templateId, userId = userId)
        val result = retryOnDuplicateKey { joinWaitingRoomService(command) }
        return WaitingRoomResponse.from(result)
    }

    @GetMapping("/coupon-templates/{templateId}/queue/me")
    fun position(
        @CurrentUserId userId: Long,
        @PathVariable templateId: Long,
    ): WaitingRoomResponse {
        val query = WaitingRoomPositionQuery(templateId = templateId, userId = userId)
        val result = retryOnDuplicateKey { getWaitingRoomPositionService(query) }
        return WaitingRoomResponse.from(result)
    }
}
