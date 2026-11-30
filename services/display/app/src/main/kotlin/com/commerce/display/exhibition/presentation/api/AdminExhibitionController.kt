package com.commerce.display.exhibition.presentation.api

import com.commerce.display.config.OpenApiConfig
import com.commerce.display.config.SecurityConfig
import com.commerce.display.exhibition.application.CreateExhibitionService
import com.commerce.display.exhibition.application.GetAdminExhibitionService
import com.commerce.display.exhibition.application.ListExhibitionsService
import com.commerce.display.exhibition.application.dto.GetAdminExhibitionQuery
import com.commerce.display.exhibition.presentation.api.dto.AdminExhibitionResponse
import com.commerce.display.exhibition.presentation.api.dto.CreateExhibitionRequest
import com.commerce.display.exhibition.presentation.api.dto.CreatedExhibitionResponse
import com.commerce.display.exhibition.presentation.api.dto.ExhibitionListResponse
import com.commerce.display.exhibition.presentation.api.dto.ListExhibitionsParams
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RestController

@RestController
@SecurityRequirement(name = OpenApiConfig.USER_JWT, scopes = [SecurityConfig.ADMIN_ROLE])
class AdminExhibitionController(
    private val createExhibitionService: CreateExhibitionService,
    private val getAdminExhibitionService: GetAdminExhibitionService,
    private val listExhibitionsService: ListExhibitionsService,
) {
    @Operation(summary = "기획전 만들기")
    @ApiResponse(responseCode = "201", description = "Created")
    @PostMapping("/api/v1/display/admin/exhibitions")
    fun create(@RequestBody @Valid request: CreateExhibitionRequest): ResponseEntity<CreatedExhibitionResponse> {
        val command = request.toCommand()
        val result = createExhibitionService(command)
        val response = CreatedExhibitionResponse.from(result)
        return ResponseEntity
            .status(HttpStatus.CREATED)
            .body(response)
    }

    @Operation(summary = "기획전 목록")
    @GetMapping("/api/v1/display/admin/exhibitions")
    fun list(@Valid params: ListExhibitionsParams): ResponseEntity<ExhibitionListResponse> {
        val query = params.toQuery()
        val result = listExhibitionsService(query)
        val response = ExhibitionListResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @Operation(summary = "기획전 조회(편집용)")
    @GetMapping("/api/v1/display/admin/exhibitions/{exhibitionId}")
    fun get(@PathVariable exhibitionId: Long): ResponseEntity<AdminExhibitionResponse> {
        val query = GetAdminExhibitionQuery(exhibitionId)
        val result = getAdminExhibitionService(query)
        val response = AdminExhibitionResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }
}
