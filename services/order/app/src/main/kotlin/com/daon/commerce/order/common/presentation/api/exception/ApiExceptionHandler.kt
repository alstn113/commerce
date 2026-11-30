package com.daon.commerce.order.common.presentation.api.exception

import com.daon.commerce.order.common.application.exception.BaseException
import com.daon.commerce.order.common.presentation.api.dto.ErrorResponse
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
        val exceptionName = exception.javaClass.simpleName
        when {
            errorType == ErrorType.INTERNAL_SERVER_ERROR -> log.error("unmapped {}", exceptionName, exception)
            errorType.status.is5xxServerError -> log.warn("{} -> {}", exceptionName, errorType.code, exception)
            else -> log.info("{} -> {}", exceptionName, errorType.code)
        }
        return ResponseEntity.status(errorType.status).body(ErrorResponse(errorType.code))
    }
}
