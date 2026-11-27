package com.daon.commerce.coupon.common.presentation.api.exception

import com.daon.commerce.coupon.common.application.exception.BaseException
import com.daon.commerce.coupon.common.presentation.api.dto.ErrorResponse
import com.daon.commerce.coupon.common.presentation.api.dto.FieldErrorResponse
import com.daon.commerce.coupon.issue.application.exception.CouponAlreadyIssuedException
import org.slf4j.LoggerFactory
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import tools.jackson.core.JacksonException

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
        val userCouponId = (exception as? CouponAlreadyIssuedException)?.userCouponId
        val body = ErrorResponse(code = errorType.code, userCouponId = userCouponId)
        return ResponseEntity.status(errorType.status).body(body)
    }

    @ExceptionHandler(HttpMessageNotReadableException::class)
    fun unreadable(exception: HttpMessageNotReadableException): ResponseEntity<ErrorResponse> {
        val field = (exception.cause as? JacksonException)?.path?.lastOrNull()?.propertyName
        val errorType = UNREADABLE_FIELD_ERRORS[field] ?: ErrorType.BAD_REQUEST
        log.info("{}: {}", errorType.code, exception.message)
        return ResponseEntity.status(errorType.status).body(ErrorResponse(errorType.code))
    }

    @ExceptionHandler(IllegalArgumentException::class)
    fun badRequest(exception: IllegalArgumentException): ResponseEntity<FieldErrorResponse> {
        log.info("BAD_REQUEST: {}", exception.message)
        return ResponseEntity.badRequest().body(FieldErrorResponse(code = "BAD_REQUEST", field = exception.message))
    }

    companion object {
        private val UNREADABLE_FIELD_ERRORS = mapOf("reason" to ErrorType.BAD_REASON, "fault" to ErrorType.BAD_FAULT)
    }
}
