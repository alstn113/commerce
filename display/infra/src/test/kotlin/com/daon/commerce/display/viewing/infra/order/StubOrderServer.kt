package com.daon.commerce.display.viewing.infra.order

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class StubOrderServer : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("localhost", 0), 0)
    val tokens = CopyOnWriteArrayList<String?>()
    val queries = CopyOnWriteArrayList<String>()
    val url: String

    @Volatile var status: Int = 200

    @Volatile var body: String = """{"items":[]}"""

    @Volatile var delayMillis: Long = 0

    init {
        server.createContext("/internal/display/products") { exchange ->
            tokens += exchange.requestHeaders.getFirst("X-Internal-Service-Token")
            queries += exchange.requestURI.rawQuery
            if (delayMillis > 0) {
                CountDownLatch(1).await(delayMillis, TimeUnit.MILLISECONDS)
            }
            val bytes = body.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { stream -> stream.write(bytes) }
            exchange.close()
        }
        server.executor = Executors.newFixedThreadPool(HANDLER_THREADS) { task ->
            Thread(task, "stub-order").apply { isDaemon = true }
        }
        server.start()
        url = "http://localhost:${server.address.port}"
    }

    override fun close() {
        server.stop(0)
    }

    companion object {
        private const val HANDLER_THREADS = 4
    }
}
