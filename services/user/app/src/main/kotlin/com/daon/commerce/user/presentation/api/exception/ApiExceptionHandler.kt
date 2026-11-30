package com.daon.commerce.user.presentation.api.exception

import com.daon.commerce.user.application.exception.BaseException
import com.daon.commerce.user.presentation.api.dto.ErrorResponse
import org.slf4j.LoggerFactory
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.MethodArgumentNotValidException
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

    @ExceptionHandler(MethodArgumentNotValidException::class)
    fun invalid(exception: MethodArgumentNotValidException): ResponseEntity<ErrorResponse> {
        val field = exception.bindingResult.fieldError?.field
        log.info("{} -> {} field={}", exception.javaClass.simpleName, ErrorType.BAD_REQUEST.code, field)
        val body = ErrorResponse(
            code = ErrorType.BAD_REQUEST.code,
            field = field,
        )
        return ResponseEntity.status(ErrorType.BAD_REQUEST.status).body(body)
    }
}
