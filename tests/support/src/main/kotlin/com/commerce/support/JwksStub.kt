package com.commerce.support

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.Executors

object JwksStub {
    private const val JWKS_PATH = "/.well-known/jwks.json"

    val jwkSetUri: String by lazy {
        val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
        server.executor = Executors.newCachedThreadPool { task ->
            Thread(task, "jwks-stub").apply { isDaemon = true }
        }
        server.createContext(JWKS_PATH) { exchange ->
            val body = TestJwt.jwks.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { stream -> stream.write(body) }
        }
        server.start()
        "http://localhost:${server.address.port}$JWKS_PATH"
    }
}
