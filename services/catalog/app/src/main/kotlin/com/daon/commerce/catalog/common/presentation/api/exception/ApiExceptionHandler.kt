package com.daon.commerce.catalog.common.presentation.api.exception

import com.daon.commerce.catalog.common.application.exception.BaseException
import com.daon.commerce.catalog.common.presentation.api.dto.ErrorResponse
import org.slf4j.LoggerFactory
import org.springframework.http.HttpHeaders
import org.springframework.http.ResponseEntity
import org.springframework.validation.BindException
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
        val response = ResponseEntity.status(errorType.status)
        if (errorType == ErrorType.SEARCH_UNAVAILABLE) {
            response.header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
        }
        return response.body(ErrorResponse(errorType.code))
    }

    @ExceptionHandler(BindException::class)
    fun invalid(exception: BindException): ResponseEntity<ErrorResponse> {
        val exceptionName = exception.javaClass.simpleName
        log.info("{} -> {} field={}", exceptionName, ErrorType.BAD_REQUEST.code, exception.fieldError?.field)
        return ResponseEntity.status(ErrorType.BAD_REQUEST.status).body(ErrorResponse(ErrorType.BAD_REQUEST.code))
    }

    companion object {
        private const val RETRY_AFTER_SECONDS = "1"
    }
}
