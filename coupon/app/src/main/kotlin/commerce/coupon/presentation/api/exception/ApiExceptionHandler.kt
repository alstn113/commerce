package commerce.coupon.presentation.api.exception

import commerce.coupon.application.exception.BaseException
import commerce.coupon.application.exception.CouponAlreadyIssuedException
import commerce.coupon.presentation.api.dto.ErrorResponse
import commerce.coupon.presentation.api.dto.FieldErrorResponse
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
        if (errorType.status.is5xxServerError) {
            log.warn("{}: {}", errorType.code, exception.message)
        } else {
            log.info("{}: {}", errorType.code, exception.message)
        }
        val userCouponId = (exception as? CouponAlreadyIssuedException)?.userCouponId
        return ResponseEntity.status(errorType.status).body(ErrorResponse(errorType.code, userCouponId))
    }

    /** 잘못된 템플릿 값(require 실패)은 500이 아니라 400. */
    @ExceptionHandler(IllegalArgumentException::class)
    fun badRequest(exception: IllegalArgumentException): ResponseEntity<FieldErrorResponse> {
        log.info("BAD_REQUEST: {}", exception.message)
        return ResponseEntity.badRequest().body(FieldErrorResponse("BAD_REQUEST", exception.message))
    }
}
