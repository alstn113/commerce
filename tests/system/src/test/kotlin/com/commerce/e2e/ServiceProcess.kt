package com.commerce.e2e

import io.kotest.matchers.shouldBe
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

class ServiceProcess(
    private val name: String,
    private val jar: String,
    val port: Int,
    private val managementPort: Int,
    private val arguments: List<String>,
) {
    val url = "http://localhost:$port"
    val managementUrl = "http://127.0.0.1:$managementPort"
    private val logFile = File("build/e2e-$name.log")
    private var process: Process? = null

    fun start(): ServiceProcess {
        check(process?.isAlive != true) { "$name 가 이미 떠 있음" }
        if (process == null) {
            logFile.delete()
        }
        val command = listOf(
            File(System.getProperty("java.home"), "bin/java").path,
            "-Xmx$HEAP",
            "-jar",
            jar,
            "--server.port=$port",
            "--management.server.port=$managementPort",
        ) + arguments
        val started = ProcessBuilder(command)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.appendTo(logFile))
            .start()
        Runtime.getRuntime().addShutdownHook(Thread { started.destroyForcibly() })
        process = started
        return this
    }

    fun awaitStarted() {
        eventually(STARTUP_TIMEOUT_MILLIS) {
            check(isAlive) { "$name 가 기동 중에 종료됨: $logFile" }
            isListening() shouldBe true
        }
    }

    fun stop() {
        val stopping = checkNotNull(process) { "$name 가 뜬 적 없음" }
        stopping.destroy()
        check(stopping.waitFor(STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS)) { "$name 가 종료하지 않음: $logFile" }
    }

    fun exitedWithFailure(): Boolean {
        val exited = checkNotNull(process) { "$name 가 뜬 적 없음" }
        return exited.waitFor(STARTUP_TIMEOUT_SECONDS, TimeUnit.SECONDS) && exited.exitValue() != 0
    }

    fun log(): String {
        return logFile.readText()
    }

    private val isAlive: Boolean
        get() {
            return process?.isAlive == true
        }

    private fun isListening(): Boolean {
        return try {
            Socket().use { socket -> socket.connect(InetSocketAddress("localhost", port), CONNECT_TIMEOUT_MILLIS) }
            true
        } catch (ignored: IOException) {
            false
        }
    }

    companion object {
        private const val HEAP = "512m"
        private const val STARTUP_TIMEOUT_SECONDS = 120L
        private const val STARTUP_TIMEOUT_MILLIS = STARTUP_TIMEOUT_SECONDS * 1_000
        private const val STOP_TIMEOUT_SECONDS = 30L
        private const val CONNECT_TIMEOUT_MILLIS = 200
    }
}
