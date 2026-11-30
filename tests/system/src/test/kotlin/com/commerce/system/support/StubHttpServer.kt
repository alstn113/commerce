package com.commerce.system.support

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class StubHttpServer(threadName: String) : AutoCloseable {
    val rejectedTokens = AtomicInteger()
    val url: String

    private val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
    private val executorService: ExecutorService = Executors.newFixedThreadPool(HANDLER_THREADS) { task ->
        Thread(task, threadName).apply { isDaemon = true }
    }

    init {
        server.executor = executorService
        url = "http://localhost:${server.address.port}"
    }

    fun route(path: String, respond: (HttpExchange) -> Unit) {
        server.createContext(path) { exchange -> handle(exchange, respond) }
    }

    fun start() {
        server.start()
    }

    fun queryOf(exchange: HttpExchange): Map<String, String> {
        val raw = exchange.requestURI.rawQuery ?: return emptyMap()
        return raw
            .split("&")
            .filter { pair -> pair.isNotBlank() }
            .associate { pair ->
                URLDecoder.decode(pair.substringBefore('='), Charsets.UTF_8) to
                    URLDecoder.decode(pair.substringAfter('=', ""), Charsets.UTF_8)
            }
    }

    fun send(exchange: HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(status, bytes.size.toLong())
        exchange.responseBody.use { stream -> stream.write(bytes) }
    }

    override fun close() {
        server.stop(0)
        executorService.shutdownNow()
    }

    private fun handle(exchange: HttpExchange, respond: (HttpExchange) -> Unit) {
        try {
            val token = exchange.requestHeaders.getFirst("X-Internal-Service-Token")
            if (token != Env.internalServiceToken) {
                rejectedTokens.incrementAndGet()
                send(exchange, STATUS_UNAUTHORIZED, """{"code":"UNAUTHORIZED"}""")
                return
            }
            respond(exchange)
        } finally {
            exchange.close()
        }
    }

    companion object {
        private const val STATUS_UNAUTHORIZED = 401
        private const val HANDLER_THREADS = 32
    }
}
