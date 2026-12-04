package com.commerce.display.common.presentation.api.exception

import com.commerce.display.common.presentation.api.dto.ErrorResponse
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.http.MediaType
import org.springframework.security.core.AuthenticationException
import org.springframework.security.web.AuthenticationEntryPoint
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
import org.springframework.stereotype.Component
import tools.jackson.databind.ObjectMapper

@Component
class UnauthorizedEntryPoint(private val objectMapper: ObjectMapper) : AuthenticationEntryPoint {
    private val apiRoute = PathPatternRequestMatcher.withDefaults().matcher("/api/**")

    override fun commence(
        request: HttpServletRequest,
        response: HttpServletResponse,
        authException: AuthenticationException,
    ) {
        response.status = ErrorType.UNAUTHORIZED.status.value()
        if (apiRoute.matches(request)) {
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer")
        }
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        objectMapper.writeValue(response.outputStream, ErrorResponse(ErrorType.UNAUTHORIZED.code))
    }
}
