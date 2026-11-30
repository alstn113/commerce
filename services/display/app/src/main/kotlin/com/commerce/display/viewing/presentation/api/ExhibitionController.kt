package com.commerce.display.viewing.presentation.api

import com.commerce.display.viewing.application.GetExhibitionService
import com.commerce.display.viewing.application.dto.GetExhibitionQuery
import com.commerce.display.viewing.presentation.api.dto.ExhibitionResponse
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController

@RestController
class ExhibitionController(private val getExhibitionService: GetExhibitionService) {
    @Operation(summary = "전시 지면 조회")
    @GetMapping("/api/v1/display/exhibitions/{exhibitionId}")
    fun get(@PathVariable exhibitionId: Long): ResponseEntity<ExhibitionResponse> {
        val query = GetExhibitionQuery(exhibitionId)
        val result = getExhibitionService(query)
        val cacheControl = if (result.maxAge.isZero) {
            CacheControl.noStore()
        } else {
            CacheControl
                .maxAge(result.maxAge)
                .cachePublic()
        }
        val response = ExhibitionResponse.from(result)
        return ResponseEntity
            .ok()
            .cacheControl(cacheControl)
            .body(response)
    }
}
