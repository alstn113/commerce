package commerce.coupon.common.presentation.api.exception

import commerce.coupon.common.application.exception.BaseException
import commerce.coupon.common.presentation.api.dto.ErrorResponse
import commerce.coupon.common.presentation.api.dto.FieldErrorResponse
import commerce.coupon.issue.application.exception.CouponAlreadyIssuedException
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
        val userCouponId = (exception as? CouponAlreadyIssuedException)?.userCouponId
        val body = ErrorResponse(code = errorType.code, userCouponId = userCouponId)
        return ResponseEntity.status(errorType.status).body(body)
    }

    @ExceptionHandler(IllegalArgumentException::class)
    fun badRequest(exception: IllegalArgumentException): ResponseEntity<FieldErrorResponse> {
        log.info("BAD_REQUEST: {}", exception.message)
        return ResponseEntity.badRequest().body(FieldErrorResponse(code = "BAD_REQUEST", field = exception.message))
    }
}
