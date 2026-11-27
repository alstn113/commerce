package commerce.order.common.presentation.api.exception

import commerce.order.common.application.exception.BaseException
import commerce.order.common.presentation.api.dto.ErrorResponse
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
        when {
            errorType == ErrorType.INTERNAL_SERVER_ERROR -> log.error("unmapped {}", exception.javaClass.simpleName, exception)
            errorType.status.is5xxServerError -> log.warn("{} -> {}", exception.javaClass.simpleName, errorType.code, exception)
            else -> log.info("{} -> {}", exception.javaClass.simpleName, errorType.code)
        }
        return ResponseEntity.status(errorType.status).body(ErrorResponse(errorType.code))
    }
}
