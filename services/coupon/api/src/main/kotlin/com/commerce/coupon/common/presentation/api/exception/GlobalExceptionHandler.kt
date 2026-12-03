package com.commerce.coupon.common.presentation.api.exception

import com.commerce.coupon.common.application.exception.BaseException
import com.commerce.coupon.common.presentation.api.dto.ErrorResponse
import com.commerce.coupon.issue.application.exception.CouponAlreadyIssuedException
import org.slf4j.LoggerFactory
import org.springframework.dao.DataAccessResourceFailureException
import org.springframework.dao.TransientDataAccessException
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.transaction.CannotCreateTransactionException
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
        val userCouponId = (exception as? CouponAlreadyIssuedException)?.userCouponId
        val body = ErrorResponse(code = errorType.code, userCouponId = userCouponId)
        return ResponseEntity.status(errorType.status).body(body)
    }

    @ExceptionHandler(
        TransientDataAccessException::class,
        DataAccessResourceFailureException::class,
        CannotCreateTransactionException::class,
    )
    fun handleDatabaseUnavailable(exception: Exception): ResponseEntity<ErrorResponse> {
        val errorType = ErrorType.SERVICE_UNAVAILABLE
        log.warn("{} -> {}", exception.javaClass.simpleName, errorType.code)
        return ResponseEntity.status(errorType.status).body(ErrorResponse(errorType.code))
    }

    @ExceptionHandler(Exception::class)
    fun handleException(exception: Exception): ResponseEntity<ErrorResponse>? {
        if (DisconnectedClientHelper.isClientDisconnectedException(exception)) {
            return null
        }
        val errorType = ErrorType.INTERNAL_SERVER_ERROR
        log.error("unexpected {}", exception.javaClass.simpleName, exception)
        return ResponseEntity.status(errorType.status).body(ErrorResponse(errorType.code))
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
            statusCode.is4xxClientError -> ErrorType.BAD_REQUEST
            else -> ErrorType.INTERNAL_SERVER_ERROR
        }
    }
}
