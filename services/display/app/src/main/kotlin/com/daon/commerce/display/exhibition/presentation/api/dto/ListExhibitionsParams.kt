package com.daon.commerce.display.exhibition.presentation.api.dto

import com.daon.commerce.display.exhibition.application.dto.ListExhibitionsQuery
import jakarta.validation.constraints.Max
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.Positive

data class ListExhibitionsParams(
    @field:Positive
    val before: Long? = null,
    @field:Min(1)
    @field:Max(MAX_SIZE.toLong())
    val size: Int = DEFAULT_SIZE,
) {
    fun toQuery(): ListExhibitionsQuery {
        return ListExhibitionsQuery(before = before, size = size)
    }

    companion object {
        const val DEFAULT_SIZE = 20
        const val MAX_SIZE = 50
    }
}
