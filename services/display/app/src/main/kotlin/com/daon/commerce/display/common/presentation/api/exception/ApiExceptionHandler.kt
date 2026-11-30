package com.daon.commerce.display.common.presentation.api.exception

import com.daon.commerce.display.common.application.exception.BaseException
import com.daon.commerce.display.common.presentation.api.dto.ErrorResponse
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory
import org.springframework.http.CacheControl
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.validation.BindException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingServletRequestParameterException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.HandlerMethodValidationException
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException

@RestControllerAdvice
class ApiExceptionHandler {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(BaseException::class)
    fun handle(exception: BaseException, request: HttpServletRequest): ResponseEntity<ErrorResponse> {
        val errorType = errorTypeOf(exception)
        val exceptionName = exception.javaClass.simpleName
        when {
            errorType == ErrorType.INTERNAL_SERVER_ERROR ->
                log.error("unmapped {} {} {}", exceptionName, request.method, request.requestURI, exception)

            errorType.status.is5xxServerError ->
                log.warn("{} -> {} {} {}", exceptionName, errorType.code, request.method, request.requestURI)

            else -> log.info("{} -> {} {} {}", exceptionName, errorType.code, request.method, request.requestURI)
        }
        return respond(errorType)
    }

    @ExceptionHandler(
        BindException::class,
        MissingServletRequestParameterException::class,
        MethodArgumentNotValidException::class,
        HandlerMethodValidationException::class,
        HttpMessageNotReadableException::class,
        MethodArgumentTypeMismatchException::class,
    )
    fun handleInvalidInput(exception: Exception): ResponseEntity<ErrorResponse> {
        log.info("{} -> {}", exception.javaClass.simpleName, ErrorType.INVALID_EXHIBITION.code)
        return respond(ErrorType.INVALID_EXHIBITION)
    }

    private fun respond(errorType: ErrorType): ResponseEntity<ErrorResponse> {
        return ResponseEntity
            .status(errorType.status)
            .cacheControl(CacheControl.noStore())
            .body(ErrorResponse(errorType.code))
    }
}
