package com.commerce.coupon.issue.presentation.api

import com.commerce.coupon.common.presentation.api.CurrentUserId
import com.commerce.coupon.config.ApiOnly
import com.commerce.coupon.config.OpenApiConfig
import com.commerce.coupon.config.SecurityConfig
import com.commerce.coupon.issue.application.CreateTemplateService
import com.commerce.coupon.issue.application.GetUserCouponsService
import com.commerce.coupon.issue.application.IssueCouponService
import com.commerce.coupon.issue.application.dto.IssueCouponCommand
import com.commerce.coupon.issue.application.dto.UserCouponsQuery
import com.commerce.coupon.issue.presentation.api.dto.CreateTemplateRequest
import com.commerce.coupon.issue.presentation.api.dto.IssuedCouponResponse
import com.commerce.coupon.issue.presentation.api.dto.TemplateResponse
import com.commerce.coupon.issue.presentation.api.dto.UserCouponResponse
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class IssueController(
    private val createTemplateService: CreateTemplateService,
    private val issueCouponService: IssueCouponService,
    private val getUserCouponsService: GetUserCouponsService,
) {
    @Operation(summary = "쿠폰 템플릿 만들기")
    @SecurityRequirement(name = OpenApiConfig.USER_JWT, scopes = [SecurityConfig.ADMIN_ROLE])
    @PostMapping("/api/v1/coupon-templates")
    fun createTemplate(@RequestBody @Valid request: CreateTemplateRequest): ResponseEntity<TemplateResponse> {
        val command = request.toCommand()
        val templateId = createTemplateService(command)
        val response = TemplateResponse(templateId)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @Operation(summary = "쿠폰 발급")
    @SecurityRequirement(name = OpenApiConfig.USER_JWT)
    @PostMapping("/api/v1/coupon-templates/{templateId}/issue")
    fun issue(@CurrentUserId userId: Long, @PathVariable templateId: Long): ResponseEntity<IssuedCouponResponse> {
        val command = IssueCouponCommand(
            templateId = templateId,
            userId = userId,
        )
        val result = issueCouponService(command)
        val response = IssuedCouponResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @Operation(summary = "내 쿠폰 목록")
    @SecurityRequirement(name = OpenApiConfig.USER_JWT)
    @GetMapping("/api/v1/users/me/coupons")
    fun coupons(@CurrentUserId userId: Long): ResponseEntity<List<UserCouponResponse>> {
        val query = UserCouponsQuery(userId)
        val results = getUserCouponsService(query)
        val response = results.map { result -> UserCouponResponse.from(result) }
        return ResponseEntity
            .ok()
            .body(response)
    }
}
