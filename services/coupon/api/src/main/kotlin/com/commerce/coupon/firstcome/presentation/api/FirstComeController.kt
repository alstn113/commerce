package com.commerce.coupon.firstcome.presentation.api

import com.commerce.coupon.common.presentation.api.CurrentUserId
import com.commerce.coupon.firstcome.application.EnterFirstComeService
import com.commerce.coupon.firstcome.application.GetFirstComeAvailabilityService
import com.commerce.coupon.firstcome.application.GetFirstComeIssueResultService
import com.commerce.coupon.firstcome.application.dto.EnterFirstComeCommand
import com.commerce.coupon.firstcome.application.dto.FirstComeAvailabilityQuery
import com.commerce.coupon.firstcome.application.dto.FirstComeIssueResultQuery
import com.commerce.coupon.firstcome.presentation.api.dto.FirstComeAvailabilityResponse
import com.commerce.coupon.firstcome.presentation.api.dto.FirstComeIssueResultResponse
import com.commerce.coupon.firstcome.presentation.api.dto.StatusResponse
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RestController

@RestController
class FirstComeController(
    private val enterFirstComeService: EnterFirstComeService,
    private val getFirstComeAvailabilityService: GetFirstComeAvailabilityService,
    private val getFirstComeIssueResultService: GetFirstComeIssueResultService,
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

    @GetMapping("/api/v1/coupon-templates/{templateId}/entries/availability")
    fun availability(@PathVariable templateId: Long): ResponseEntity<FirstComeAvailabilityResponse> {
        val query = FirstComeAvailabilityQuery(templateId)
        val result = getFirstComeAvailabilityService(query)
        val response = FirstComeAvailabilityResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @GetMapping("/api/v1/coupon-templates/{templateId}/entries/me")
    fun entry(@CurrentUserId userId: Long, @PathVariable templateId: Long): ResponseEntity<Any> {
        val query = FirstComeIssueResultQuery(templateId = templateId, userId = userId)
        val result = getFirstComeIssueResultService(query)
        val response = if (result == null) {
            StatusResponse("NONE")
        } else {
            FirstComeIssueResultResponse.from(result)
        }
        return ResponseEntity
            .ok()
            .body(response)
    }
}
