package com.daon.commerce.user.presentation.api

import com.nimbusds.jose.jwk.JWKSet
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
class JwksController(private val jwkSet: JWKSet) {
    @GetMapping("/.well-known/jwks.json", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun keys(): String {
        return jwkSet.toPublicJWKSet().toString()
    }
}
