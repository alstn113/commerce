package com.daon.commerce.catalog.common.presentation.api.exception

import com.daon.commerce.catalog.common.application.exception.BaseException
import com.daon.commerce.catalog.common.presentation.api.dto.ErrorResponse
import org.slf4j.LoggerFactory
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

@RestControllerAdvice
class ApiExceptionHandler {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(BaseException::class)
    fun handle(exception: BaseException): ResponseEntity<ErrorResponse> {
        val errorType = errorTypeOf(exception)
        if (errorType == ErrorType.INTERNAL_SERVER_ERROR) {
            log.error("unmapped {}", exception.javaClass.simpleName, exception)
        } else if (errorType.status.is5xxServerError) {
            log.warn("{}: {}", errorType.code, exception.message)
        } else {
            log.info("{}: {}", errorType.code, exception.message)
        }
        return ResponseEntity.status(errorType.status).body(ErrorResponse(errorType.code))
    }
}
