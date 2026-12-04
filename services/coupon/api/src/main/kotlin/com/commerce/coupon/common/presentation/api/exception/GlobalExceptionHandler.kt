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

    @ExceptionHandler(
        TransientDataAccessException::class,
        DataAccessResourceFailureException::class,
        CannotCreateTransactionException::class,
    )
    fun handleDatabaseUnavailable(exception: Exception, request: WebRequest): ResponseEntity<Any>? {
        val errorType = ErrorType.SERVICE_UNAVAILABLE
        log.warn("{} -> {}", exception.javaClass.simpleName, errorType.code)
        return super.handleExceptionInternal(
            exception,
            ErrorResponse(errorType.code),
            HttpHeaders.EMPTY,
            errorType.status,
            request,
        )
    }

    @ExceptionHandler(BaseException::class)
    fun handleBaseException(exception: BaseException, request: WebRequest): ResponseEntity<Any>? {
        val errorType = errorTypeOf(exception) ?: return unexpectedError(exception, request)
        if (errorType.status == HttpStatus.SERVICE_UNAVAILABLE) {
            log.warn("{} -> {}", exception.javaClass.simpleName, errorType.code)
        }
        val userCouponId = (exception as? CouponAlreadyIssuedException)?.userCouponId
        return super.handleExceptionInternal(
            exception,
            ErrorResponse(code = errorType.code, userCouponId = userCouponId),
            HttpHeaders.EMPTY,
            errorType.status,
            request,
        )
    }

    @ExceptionHandler(Exception::class)
    fun handleApplicationException(exception: Exception, request: WebRequest): ResponseEntity<Any>? {
        if (DisconnectedClientHelper.isClientDisconnectedException(exception)) {
            return null
        }
        return unexpectedError(exception, request)
    }

    private fun unexpectedError(exception: Exception, request: WebRequest): ResponseEntity<Any>? {
        log.error("unexpected {}", exception.javaClass.simpleName, exception)
        val errorType = ErrorType.INTERNAL_SERVER_ERROR
        return super.handleExceptionInternal(
            exception,
            ErrorResponse(errorType.code),
            HttpHeaders.EMPTY,
            errorType.status,
            request,
        )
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
        if (statusCode.isSameCodeAs(HttpStatus.INTERNAL_SERVER_ERROR)) {
            log.error("unexpected {}", exception.javaClass.simpleName, exception)
        }
        return super.handleExceptionInternal(
            exception,
            ErrorResponse(code = errorType.code, field = field),
            headers,
            statusCode,
            request,
        )
    }

    override fun createResponseEntity(
        body: Any?,
        headers: HttpHeaders,
        statusCode: HttpStatusCode,
        request: WebRequest,
    ): ResponseEntity<Any> {
        val responseHeaders = HttpHeaders()
        responseHeaders.addAll(headers)
        // 왜: 요청한 형식을 지원하지 않는 경우에도 오류 본문은 JSON으로 보냅니다.
        responseHeaders.contentType = MediaType.APPLICATION_JSON
        return super.createResponseEntity(body, responseHeaders, statusCode, request)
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
