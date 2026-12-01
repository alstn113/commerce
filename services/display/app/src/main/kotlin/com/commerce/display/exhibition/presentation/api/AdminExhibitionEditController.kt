package com.commerce.display.exhibition.presentation.api

import com.commerce.display.exhibition.application.DeleteExhibitionService
import com.commerce.display.exhibition.application.PublishExhibitionService
import com.commerce.display.exhibition.application.ReplaceExhibitionService
import com.commerce.display.exhibition.application.WithdrawExhibitionService
import com.commerce.display.exhibition.application.dto.DeleteExhibitionCommand
import com.commerce.display.exhibition.application.dto.WithdrawExhibitionCommand
import com.commerce.display.exhibition.presentation.api.dto.ExhibitionVersionResponse
import com.commerce.display.exhibition.presentation.api.dto.PublishExhibitionRequest
import com.commerce.display.exhibition.presentation.api.dto.ReplaceExhibitionRequest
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
class AdminExhibitionEditController(
    private val replaceExhibitionService: ReplaceExhibitionService,
    private val publishExhibitionService: PublishExhibitionService,
    private val withdrawExhibitionService: WithdrawExhibitionService,
    private val deleteExhibitionService: DeleteExhibitionService,
) {
    @PutMapping("/api/v1/display/admin/exhibitions/{exhibitionId}")
    fun replace(
        @PathVariable exhibitionId: Long,
        @Valid @RequestBody request: ReplaceExhibitionRequest,
    ): ResponseEntity<ExhibitionVersionResponse> {
        val command = request.toCommand(exhibitionId)
        val result = replaceExhibitionService(command)
        val response = ExhibitionVersionResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @PostMapping("/api/v1/display/admin/exhibitions/{exhibitionId}/publish")
    fun publish(
        @PathVariable exhibitionId: Long,
        @Valid @RequestBody request: PublishExhibitionRequest,
    ): ResponseEntity<ExhibitionVersionResponse> {
        val command = request.toCommand(exhibitionId)
        val result = publishExhibitionService(command)
        val response = ExhibitionVersionResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @PostMapping("/api/v1/display/admin/exhibitions/{exhibitionId}/withdraw")
    fun withdraw(@PathVariable exhibitionId: Long): ResponseEntity<ExhibitionVersionResponse> {
        val command = WithdrawExhibitionCommand(exhibitionId)
        val result = withdrawExhibitionService(command)
        val response = ExhibitionVersionResponse.from(result)
        return ResponseEntity
            .ok()
            .body(response)
    }

    @DeleteMapping("/api/v1/display/admin/exhibitions/{exhibitionId}")
    fun delete(@PathVariable exhibitionId: Long, @RequestParam expectedVersion: Long): ResponseEntity<Void> {
        val command = DeleteExhibitionCommand(exhibitionId, expectedVersion)
        deleteExhibitionService(command)
        return ResponseEntity
            .noContent()
            .build()
    }
}
