package com.commerce.display.exhibition.presentation.api

import com.commerce.display.config.OpenApiConfig
import com.commerce.display.config.SecurityConfig
import com.commerce.display.exhibition.application.DeleteExhibitionService
import com.commerce.display.exhibition.application.PublishExhibitionService
import com.commerce.display.exhibition.application.ReplaceExhibitionService
import com.commerce.display.exhibition.application.WithdrawExhibitionService
import com.commerce.display.exhibition.application.dto.DeleteExhibitionCommand
import com.commerce.display.exhibition.application.dto.WithdrawExhibitionCommand
import com.commerce.display.exhibition.presentation.api.dto.ExhibitionVersionResponse
import com.commerce.display.exhibition.presentation.api.dto.PublishExhibitionRequest
import com.commerce.display.exhibition.presentation.api.dto.ReplaceExhibitionRequest
import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.responses.ApiResponse
import io.swagger.v3.oas.annotations.security.SecurityRequirement
import jakarta.validation.Valid
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@SecurityRequirement(name = OpenApiConfig.USER_JWT, scopes = [SecurityConfig.ADMIN_ROLE])
class AdminExhibitionEditController(
    private val replaceExhibitionService: ReplaceExhibitionService,
    private val publishExhibitionService: PublishExhibitionService,
    private val withdrawExhibitionService: WithdrawExhibitionService,
    private val deleteExhibitionService: DeleteExhibitionService,
) {
    @Operation(summary = "기획전 편집")
    @PutMapping("/api/v1/display/admin/exhibitions/{exhibitionId}")
    fun replace(
        @PathVariable exhibitionId: Long,
        @RequestBody @Valid request: ReplaceExhibitionRequest,
    ): ResponseEntity<ExhibitionVersionResponse> {
        val command = request.toCommand(exhibitionId)
        val result = replaceExhibitionService(command)
        val response = ExhibitionVersionResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @Operation(summary = "기획전 공개")
    @PostMapping("/api/v1/display/admin/exhibitions/{exhibitionId}/publish")
    fun publish(
        @PathVariable exhibitionId: Long,
        @RequestBody @Valid request: PublishExhibitionRequest,
    ): ResponseEntity<ExhibitionVersionResponse> {
        val command = request.toCommand(exhibitionId)
        val result = publishExhibitionService(command)
        val response = ExhibitionVersionResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @Operation(summary = "기획전 철회")
    @PostMapping("/api/v1/display/admin/exhibitions/{exhibitionId}/withdraw")
    fun withdraw(@PathVariable exhibitionId: Long): ResponseEntity<ExhibitionVersionResponse> {
        val command = WithdrawExhibitionCommand(exhibitionId)
        val result = withdrawExhibitionService(command)
        val response = ExhibitionVersionResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @Operation(summary = "기획전 삭제")
    @ApiResponse(responseCode = "204", description = "No Content")
    @DeleteMapping("/api/v1/display/admin/exhibitions/{exhibitionId}")
    fun delete(@PathVariable exhibitionId: Long, @RequestParam expectedVersion: Long): ResponseEntity<Void> {
        val command = DeleteExhibitionCommand(exhibitionId, expectedVersion)
        deleteExhibitionService(command)
        return ResponseEntity
            .noContent()
            .build()
    }
}
