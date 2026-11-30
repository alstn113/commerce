package com.commerce.gateway

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

class UpstreamStub : AutoCloseable {
    data class Received(val method: String, val path: String, val authorization: String?)

    private val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
    private val responses = ConcurrentHashMap<String, Pair<Int, String>>()

    val requests = CopyOnWriteArrayList<Received>()
    val url: String

    init {
        server.executor = Executors.newCachedThreadPool { task ->
            Thread(task, "upstream-stub").apply { isDaemon = true }
        }
        server.createContext("/") { exchange -> respond(exchange) }
        server.start()
        url = "http://localhost:${server.address.port}"
    }

    fun route(path: String, status: Int, body: String) {
        responses[path] = status to body
    }

    fun reset() {
        requests.clear()
    }

    override fun close() {
        server.stop(0)
    }

    private fun respond(exchange: HttpExchange) {
        try {
            val path = exchange.requestURI.path
            requests += Received(
                method = exchange.requestMethod,
                path = path,
                authorization = exchange.requestHeaders.getFirst("Authorization"),
            )
            val (status, body) = responses[path] ?: (STATUS_UNAUTHORIZED to UNAUTHORIZED_BODY)
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { stream -> stream.write(bytes) }
        } finally {
            exchange.close()
        }
    }

    companion object {
        private const val STATUS_UNAUTHORIZED = 401
        private const val UNAUTHORIZED_BODY = """{"code":"UNAUTHORIZED"}"""
    }
}
