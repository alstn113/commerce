package com.daon.commerce.catalog.config

import org.springframework.security.authorization.AuthorizationDecision
import org.springframework.security.authorization.AuthorizationManager
import org.springframework.security.authorization.AuthorizationResult
import org.springframework.security.core.Authentication
import org.springframework.security.web.access.intercept.RequestAuthorizationContext
import java.security.MessageDigest
import java.util.function.Supplier

class InternalServiceAuthorizationManager(internalServiceToken: String) :
    AuthorizationManager<RequestAuthorizationContext> {
    private val expectedToken = internalServiceToken.toByteArray(Charsets.UTF_8)

    override fun authorize(
        authentication: Supplier<out Authentication?>,
        context: RequestAuthorizationContext,
    ): AuthorizationResult {
        val presentedToken =
            context.request.getHeader(INTERNAL_SERVICE_TOKEN_HEADER) ?: return AuthorizationDecision(false)
        return AuthorizationDecision(MessageDigest.isEqual(expectedToken, presentedToken.toByteArray(Charsets.UTF_8)))
    }

    companion object {
        const val INTERNAL_SERVICE_TOKEN_HEADER = "X-Internal-Service-Token"
    }
}
