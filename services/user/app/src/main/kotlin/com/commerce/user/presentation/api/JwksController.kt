package com.commerce.user.presentation.api

import com.nimbusds.jose.jwk.JWKSet
import io.swagger.v3.oas.annotations.Operation
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
class JwksController(private val jwkSet: JWKSet) {
    @Operation(
        summary = "JWT 검증용 공개 키(JWKS)",
        description = "다른 서비스가 액세스 토큰의 서명을 검증하려고 받습니다. 표준 경로라 버전을 붙이지 않습니다.",
    )
    @GetMapping("/.well-known/jwks.json", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun keys(): ResponseEntity<String> {
        val response = jwkSet
            .toPublicJWKSet()
            .toString()
        return ResponseEntity
            .ok()
            .body(response)
    }
}
