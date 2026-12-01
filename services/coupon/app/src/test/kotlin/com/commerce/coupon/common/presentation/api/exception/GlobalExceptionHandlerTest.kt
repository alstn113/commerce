package com.commerce.coupon.common.presentation.api.exception

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.commerce.coupon.firstcome.application.EnterFirstComeService
import com.commerce.coupon.firstcome.application.WaitingRoomPositionHandler
import com.commerce.coupon.firstcome.application.dto.EnterFirstComeCommand
import com.commerce.coupon.firstcome.application.exception.WaitingRoomUnavailableException
import com.commerce.coupon.firstcome.domain.WaitingRoomPolicy
import com.commerce.coupon.issue.presentation.api.dto.CreateTemplateRequest
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import jakarta.validation.Valid
import org.slf4j.LoggerFactory
import org.springframework.dao.CannotAcquireLockException
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.RequestBuilder
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseBody
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping
import java.io.IOException
import java.time.Clock
import java.time.Duration

class GlobalExceptionHandlerTest :
    DescribeSpec({
        val enterFirstComeService = EnterFirstComeService(
            firstComeGate = mockk { every { enter(any(), any(), any()) } throws IllegalStateException("redis detail") },
            firstComeEntryRepository = mockk(),
            issueRequestPublisher = mockk(),
            clock = Clock.systemUTC(),
        )
        val waitingRoomPositionHandler = WaitingRoomPositionHandler(
            WaitingRoomPolicy(admitPerSecond = 500, passFor = Duration.ofSeconds(60)),
        )

        class Probe {
            @GetMapping("/probe/boom")
            @ResponseBody
            fun boom(): String {
                throw IllegalStateException("jdbc:mysql://secret-host/db")
            }

            @GetMapping("/probe/disconnect")
            @ResponseBody
            fun disconnect(): String {
                throw IOException("Broken pipe")
            }

            @GetMapping("/probe/db-down")
            @ResponseBody
            fun databaseDown(): String {
                throw CannotAcquireLockException("lock wait timeout")
            }

            @PostMapping("/probe/gate-down")
            @ResponseBody
            fun gateDown(): String {
                enterFirstComeService(EnterFirstComeCommand(templateId = 1, userId = 7))
                return "ok"
            }

            @GetMapping("/probe/queue-down")
            @ResponseBody
            fun queueDown(): String {
                waitingRoomPositionHandler.answer(templateId = 1) { throw IllegalStateException("redis detail") }
                return "ok"
            }

            @GetMapping("/probe/size")
            @ResponseBody
            fun size(@RequestParam size: Int): Map<String, Int> {
                return mapOf("size" to size)
            }

            @PostMapping("/probe/echo")
            @ResponseBody
            fun echo(@RequestBody body: Map<String, Any>): Map<String, Any> {
                return body
            }

            @PostMapping("/probe/validate")
            @ResponseBody
            fun validate(@Valid @RequestBody request: CreateTemplateRequest): Map<String, String> {
                return mapOf("name" to request.name)
            }
        }

        val mockMvc: MockMvc = MockMvcBuilders
            .standaloneSetup(Probe())
            // 왜: @Controller를 달면 통합 시험의 컴포넌트 스캔이 Probe를 실제 앱에 등록하므로 핸들러 판정을 직접 정함
            .setCustomHandlerMapping {
                object : RequestMappingHandlerMapping() {
                    override fun isHandler(beanType: Class<*>): Boolean {
                        return beanType == Probe::class.java
                    }
                }
            }.setControllerAdvice(GlobalExceptionHandler())
            .build()

        fun responseOf(request: RequestBuilder): Pair<Int, String> {
            val response = mockMvc.perform(request).andReturn().response
            return response.status to response.contentAsString
        }

        fun eventsWhile(level: Level, block: () -> Unit): List<ILoggingEvent> {
            val logger = LoggerFactory.getLogger("com.commerce.coupon") as Logger
            val appender = ListAppender<ILoggingEvent>().also { listAppender ->
                listAppender.start()
                logger.addAppender(listAppender)
            }
            try {
                block()
                return appender.list.filter { event -> event.level == level }
            } finally {
                logger.detachAppender(appender)
            }
        }

        describe("표준 MVC 예외") {
            it("없는 경로는 404와 NOT_FOUND를 준다") {
                responseOf(get("/probe/none")) shouldBe (404 to """{"code":"NOT_FOUND"}""")
            }
            it("허용하지 않는 메서드는 405와 METHOD_NOT_ALLOWED를 준다") {
                responseOf(post("/probe/boom")) shouldBe (405 to """{"code":"METHOD_NOT_ALLOWED"}""")
            }
            it("지원하지 않는 본문 형식은 415와 UNSUPPORTED_MEDIA_TYPE을 준다") {
                val request = post("/probe/echo").contentType(MediaType.TEXT_PLAIN).content("x")
                responseOf(request) shouldBe (415 to """{"code":"UNSUPPORTED_MEDIA_TYPE"}""")
            }
            it("깨진 JSON은 400을 주고 파서의 메시지를 싣지 않는다") {
                val request = post("/probe/echo").contentType(MediaType.APPLICATION_JSON).content("{")
                responseOf(request) shouldBe (400 to """{"code":"BAD_REQUEST"}""")
            }
            it("검증에 실패하면 400과 틀린 필드 이름만 준다") {
                val request = post("/probe/validate")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(
                        """{"name":"t","discountType":"RATE","discountValue":101,"minOrderAmount":0,"maxIssueCount":1,"validDays":1}""",
                    )
                responseOf(request) shouldBe (400 to """{"code":"BAD_REQUEST","field":"discountValueWithinLimit"}""")
            }
            it("빠진 쿼리 파라미터와 타입이 틀린 쿼리 파라미터는 400이다") {
                responseOf(get("/probe/size")) shouldBe (400 to """{"code":"BAD_REQUEST"}""")
                responseOf(get("/probe/size?size=abc")) shouldBe (400 to """{"code":"BAD_REQUEST"}""")
            }
            it("받을 수 없는 Accept여도 406과 NOT_ACCEPTABLE 본문을 준다") {
                val request = get("/probe/size?size=1").accept(MediaType.APPLICATION_XML)
                responseOf(request) shouldBe (406 to """{"code":"NOT_ACCEPTABLE"}""")
            }
        }

        describe("BaseException 로그") {
            it("503으로 매핑한 업무 실패는 작업명과 공개 오류 코드만 한 줄로 WARN에 스택과 함께 남긴다") {
                val events = eventsWhile(Level.WARN) {
                    GlobalExceptionHandler().handleBaseException(
                        WaitingRoomUnavailableException(IllegalStateException("redis detail")),
                    )
                }

                events shouldHaveSize 1
                events.single().formattedMessage shouldBe "WaitingRoomUnavailableException -> QUEUE_UNAVAILABLE"
                events.single().throwableProxy.className shouldBe WaitingRoomUnavailableException::class.java.name
            }
            it("Redis가 안 돼 503이 나가면 응모 서비스는 따로 남기지 않아 WARN이 한 줄이다") {
                var result: Pair<Int, String>? = null
                val events = eventsWhile(Level.WARN) { result = responseOf(post("/probe/gate-down")) }

                result shouldBe (503 to """{"code":"GATE_UNAVAILABLE"}""")
                events.map { event -> event.formattedMessage } shouldBe
                    listOf("FirstComeGateUnavailableException -> GATE_UNAVAILABLE")
            }
            it("대기열을 못 읽어 503이 나가면 순번 조회는 따로 남기지 않아 WARN이 한 줄이다") {
                var result: Pair<Int, String>? = null
                val events = eventsWhile(Level.WARN) { result = responseOf(get("/probe/queue-down")) }

                result shouldBe (503 to """{"code":"QUEUE_UNAVAILABLE"}""")
                events.map { event -> event.formattedMessage } shouldBe
                    listOf("WaitingRoomUnavailableException -> QUEUE_UNAVAILABLE")
            }
        }

        describe("예기치 않은 예외") {
            it("500과 INTERNAL_SERVER_ERROR만 주고 원문 메시지는 싣지 않으며 ERROR 로그를 스택과 함께 한 번 남긴다") {
                var result: Pair<Int, String>? = null
                val events = eventsWhile(Level.ERROR) { result = responseOf(get("/probe/boom")) }

                result shouldBe (500 to """{"code":"INTERNAL_SERVER_ERROR"}""")
                events shouldHaveSize 1
                events.single().throwableProxy.message shouldBe "jdbc:mysql://secret-host/db"
                events.single().formattedMessage shouldNotContain "secret-host"
            }
            it("클라이언트가 연결을 끊은 오류는 ERROR로 남기지 않는다") {
                eventsWhile(Level.ERROR) { responseOf(get("/probe/disconnect")) }.shouldBeEmpty()
            }
            it("DB가 일시적으로 안 되면 503과 SERVICE_UNAVAILABLE을 준다") {
                responseOf(get("/probe/db-down")) shouldBe (503 to """{"code":"SERVICE_UNAVAILABLE"}""")
            }
        }
    })
