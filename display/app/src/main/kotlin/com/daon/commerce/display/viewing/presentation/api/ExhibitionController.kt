package com.daon.commerce.display.viewing.presentation.api

import com.daon.commerce.display.viewing.application.GetExhibitionService
import com.daon.commerce.display.viewing.application.dto.GetExhibitionQuery
import com.daon.commerce.display.viewing.presentation.api.dto.ExhibitionResponse
import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RestController

@RestController
class ExhibitionController(private val getExhibitionService: GetExhibitionService) {
    @GetMapping("/display/exhibitions/{exhibitionId}")
    fun get(@PathVariable exhibitionId: Long): ResponseEntity<ExhibitionResponse> {
        val result = getExhibitionService(GetExhibitionQuery(exhibitionId))
        val cacheControl = if (result.maxAge.isZero) {
            CacheControl.noStore()
        } else {
            CacheControl.maxAge(result.maxAge).cachePublic()
        }
        return ResponseEntity.ok().cacheControl(cacheControl).body(ExhibitionResponse.from(result))
    }
}
