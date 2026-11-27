package com.daon.commerce.user.config

import com.daon.commerce.user.application.port.AccessTokenPort
import com.daon.commerce.user.infra.token.JwtAccessTokenAdapter
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.source.ImmutableJWKSet
import com.nimbusds.jose.proc.SecurityContext
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.oauth2.jwt.JwtEncoder
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder
import java.time.Clock

@Configuration
@EnableConfigurationProperties(UserProperties::class)
class UserConfig {
    @Bean
    @ConditionalOnMissingBean
    fun clock(): Clock {
        return Clock.systemUTC()
    }

    @Bean
    fun jwkSet(userProperties: UserProperties): JWKSet {
        return JWKSet(rsaSigningKey(userProperties.signingKey))
    }

    @Bean
    fun jwtEncoder(jwkSet: JWKSet): JwtEncoder {
        return NimbusJwtEncoder(ImmutableJWKSet<SecurityContext>(jwkSet))
    }

    @Bean
    fun accessTokenPort(
        jwtEncoder: JwtEncoder,
        userProperties: UserProperties,
    ): AccessTokenPort {
        return JwtAccessTokenAdapter(
            jwtEncoder = jwtEncoder,
            issuer = userProperties.tokenIssuer,
            timeToLive = userProperties.accessTokenTtl,
        )
    }
}
