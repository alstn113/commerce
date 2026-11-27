package com.daon.commerce.gateway.filter

import org.springframework.http.HttpStatus
import org.springframework.stereotype.Component
import org.springframework.web.server.ServerWebExchange
import org.springframework.web.server.WebFilter
import org.springframework.web.server.WebFilterChain
import reactor.core.publisher.Mono

@Component
class PathGuardFilter : WebFilter {
    override fun filter(
        exchange: ServerWebExchange,
        chain: WebFilterChain,
    ): Mono<Void> {
        if (!PLAIN_PATH.matches(exchange.request.uri.rawPath)) {
            exchange.response.statusCode = HttpStatus.BAD_REQUEST
            return exchange.response.setComplete()
        }
        return chain.filter(exchange)
    }

    companion object {
        private val PLAIN_PATH = Regex("/|(/\\.?[\\w~-]+(\\.[\\w~-]+)*)+/?")
    }
}
