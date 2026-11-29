package com.daon.commerce.display.exhibition.presentation.api

import com.daon.commerce.display.exhibition.application.CreateExhibitionService
import com.daon.commerce.display.exhibition.application.GetAdminExhibitionService
import com.daon.commerce.display.exhibition.application.ListExhibitionsService
import com.daon.commerce.display.exhibition.application.dto.GetAdminExhibitionQuery
import com.daon.commerce.display.exhibition.presentation.api.dto.AdminExhibitionResponse
import com.daon.commerce.display.exhibition.presentation.api.dto.CreateExhibitionRequest
import com.daon.commerce.display.exhibition.presentation.api.dto.CreatedExhibitionResponse
import com.daon.commerce.display.exhibition.presentation.api.dto.ExhibitionListResponse
import com.daon.commerce.display.exhibition.presentation.api.dto.ListExhibitionsParams
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

@RestController
class AdminExhibitionController(
    private val createExhibitionService: CreateExhibitionService,
    private val getAdminExhibitionService: GetAdminExhibitionService,
    private val listExhibitionsService: ListExhibitionsService,
) {
    @PostMapping("/display/admin/exhibitions")
    @ResponseStatus(HttpStatus.CREATED)
    fun create(@RequestBody @Valid request: CreateExhibitionRequest): CreatedExhibitionResponse {
        val command = request.toCommand()
        val result = createExhibitionService(command)
        return CreatedExhibitionResponse.from(result)
    }

    @GetMapping("/display/admin/exhibitions")
    fun list(@Valid params: ListExhibitionsParams): ExhibitionListResponse {
        val query = params.toQuery()
        val result = listExhibitionsService(query)
        return ExhibitionListResponse.from(result)
    }

    @GetMapping("/display/admin/exhibitions/{exhibitionId}")
    fun get(@PathVariable exhibitionId: Long): AdminExhibitionResponse {
        val query = GetAdminExhibitionQuery(exhibitionId)
        val result = getAdminExhibitionService(query)
        return AdminExhibitionResponse.from(result)
    }
}
