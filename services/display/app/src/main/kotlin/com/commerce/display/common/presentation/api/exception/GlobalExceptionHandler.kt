package com.commerce.display.common.presentation.api.exception

import com.commerce.display.common.application.exception.BaseException
import com.commerce.display.common.presentation.api.dto.ErrorResponse
import org.slf4j.LoggerFactory
import org.springframework.http.CacheControl
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.validation.BindException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.context.request.WebRequest
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler
import org.springframework.web.util.DisconnectedClientHelper

@RestControllerAdvice
class GlobalExceptionHandler : ResponseEntityExceptionHandler() {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(BaseException::class)
    fun handleBaseException(exception: BaseException): ResponseEntity<ErrorResponse> {
        val errorType = errorTypeOf(exception)
        val exceptionName = exception.javaClass.simpleName
        if (errorType.status == HttpStatus.INTERNAL_SERVER_ERROR) {
            log.error("{} -> {}", exceptionName, errorType.code, exception)
        } else if (errorType.status.is5xxServerError) {
            log.warn("{} -> {}", exceptionName, errorType.code, exception)
        } else {
            log.info("{} -> {}", exceptionName, errorType.code)
        }
        return respond(errorType)
    }

    @ExceptionHandler(Exception::class)
    fun handleException(exception: Exception): ResponseEntity<ErrorResponse>? {
        if (DisconnectedClientHelper.isClientDisconnectedException(exception)) {
            return null
        }
        log.error("unexpected {}", exception.javaClass.simpleName, exception)
        return respond(ErrorType.INTERNAL_SERVER_ERROR)
    }

    override fun handleExceptionInternal(
        exception: Exception,
        body: Any?,
        headers: HttpHeaders,
        statusCode: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any>? {
        val errorType = standardErrorTypeOf(statusCode)
        val field = (exception as? BindException)?.fieldError?.field
        if (statusCode.is5xxServerError) {
            log.error("unexpected {}", exception.javaClass.simpleName, exception)
        } else {
            log.info("{} -> {} field={}", exception.javaClass.simpleName, errorType.code, field)
        }
        val jsonHeaders = HttpHeaders()
        jsonHeaders.addAll(headers)
        // 왜: Accept를 못 맞춘 406도 본문을 쓰려면 Content-Type을 미리 정해야 함
        jsonHeaders.contentType = MediaType.APPLICATION_JSON
        jsonHeaders.cacheControl = CacheControl.noStore().headerValue
        return super.handleExceptionInternal(
            exception,
            ErrorResponse(code = errorType.code, field = field),
            jsonHeaders,
            statusCode,
            request,
        )
    }

    private fun standardErrorTypeOf(statusCode: HttpStatusCode): ErrorType {
        return when {
            statusCode.isSameCodeAs(HttpStatus.NOT_FOUND) -> ErrorType.NOT_FOUND
            statusCode.isSameCodeAs(HttpStatus.METHOD_NOT_ALLOWED) -> ErrorType.METHOD_NOT_ALLOWED
            statusCode.isSameCodeAs(HttpStatus.NOT_ACCEPTABLE) -> ErrorType.NOT_ACCEPTABLE
            statusCode.isSameCodeAs(HttpStatus.UNSUPPORTED_MEDIA_TYPE) -> ErrorType.UNSUPPORTED_MEDIA_TYPE
            statusCode.is4xxClientError -> ErrorType.INVALID_EXHIBITION
            else -> ErrorType.INTERNAL_SERVER_ERROR
        }
    }

    private fun respond(errorType: ErrorType): ResponseEntity<ErrorResponse> {
        return ResponseEntity
            .status(errorType.status)
            .cacheControl(CacheControl.noStore())
            .body(ErrorResponse(errorType.code))
    }
}
