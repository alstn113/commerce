package com.daon.commerce.display.exhibition.presentation.api

import com.daon.commerce.display.exhibition.application.DeleteExhibitionService
import com.daon.commerce.display.exhibition.application.PublishExhibitionService
import com.daon.commerce.display.exhibition.application.ReplaceExhibitionService
import com.daon.commerce.display.exhibition.application.WithdrawExhibitionService
import com.daon.commerce.display.exhibition.application.dto.DeleteExhibitionCommand
import com.daon.commerce.display.exhibition.application.dto.WithdrawExhibitionCommand
import com.daon.commerce.display.exhibition.presentation.api.dto.ExhibitionVersionResponse
import com.daon.commerce.display.exhibition.presentation.api.dto.PublishExhibitionRequest
import com.daon.commerce.display.exhibition.presentation.api.dto.ReplaceExhibitionRequest
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
class AdminExhibitionEditController(
    private val replaceExhibitionService: ReplaceExhibitionService,
    private val publishExhibitionService: PublishExhibitionService,
    private val withdrawExhibitionService: WithdrawExhibitionService,
    private val deleteExhibitionService: DeleteExhibitionService,
) {
    @PutMapping("/display/admin/exhibitions/{exhibitionId}")
    fun replace(
        @PathVariable exhibitionId: Long,
        @RequestBody @Valid request: ReplaceExhibitionRequest,
    ): ExhibitionVersionResponse {
        val command = request.toCommand(exhibitionId)
        val result = replaceExhibitionService(command)
        return ExhibitionVersionResponse.from(result)
    }

    @PostMapping("/display/admin/exhibitions/{exhibitionId}/publish")
    fun publish(
        @PathVariable exhibitionId: Long,
        @RequestBody @Valid request: PublishExhibitionRequest,
    ): ExhibitionVersionResponse {
        val command = request.toCommand(exhibitionId)
        val result = publishExhibitionService(command)
        return ExhibitionVersionResponse.from(result)
    }

    @PostMapping("/display/admin/exhibitions/{exhibitionId}/withdraw")
    fun withdraw(@PathVariable exhibitionId: Long): ExhibitionVersionResponse {
        val command = WithdrawExhibitionCommand(exhibitionId)
        val result = withdrawExhibitionService(command)
        return ExhibitionVersionResponse.from(result)
    }

    @DeleteMapping("/display/admin/exhibitions/{exhibitionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun delete(@PathVariable exhibitionId: Long, @RequestParam expectedVersion: Long) {
        val command = DeleteExhibitionCommand(exhibitionId, expectedVersion)
        deleteExhibitionService(command)
    }
}
