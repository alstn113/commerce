package com.commerce.catalog.common.presentation.api.dto

import com.fasterxml.jackson.annotation.JsonInclude

@JsonInclude(JsonInclude.Include.NON_NULL)
data class ErrorResponse(val code: String, val field: String? = null)
