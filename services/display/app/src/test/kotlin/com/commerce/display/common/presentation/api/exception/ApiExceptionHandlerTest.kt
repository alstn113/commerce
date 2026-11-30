package com.commerce.display.common.presentation.api.exception

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.commerce.display.exhibition.presentation.api.dto.CreateExhibitionRequest
import com.commerce.display.viewing.application.exception.ExhibitionUnavailableException
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import jakarta.servlet.http.HttpServletRequest
import jakarta.validation.Valid
import org.slf4j.LoggerFactory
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

class ApiExceptionHandlerTest :
    DescribeSpec({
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
            fun validate(@RequestBody @Valid request: CreateExhibitionRequest): Map<String, String> {
                return mapOf("title" to request.title)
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
            }
            .setControllerAdvice(ApiExceptionHandler())
            .build()

        fun responseOf(request: RequestBuilder): Pair<Int, String> {
            val response = mockMvc.perform(request).andReturn().response
            return response.status to response.contentAsString
        }

        fun errorEventsWhile(block: () -> Unit): List<ILoggingEvent> {
            val logger = LoggerFactory.getLogger(ApiExceptionHandler::class.java) as Logger
            val appender = ListAppender<ILoggingEvent>().also { listAppender ->
                listAppender.start()
                logger.addAppender(listAppender)
            }
            try {
                block()
                return appender.list.filter { event -> event.level == Level.ERROR }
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
                responseOf(request) shouldBe (400 to """{"code":"INVALID_EXHIBITION"}""")
            }
            it("검증에 실패하면 400과 INVALID_EXHIBITION과 틀린 필드 이름만 주고 캐시하지 않는다") {
                val request = post("/probe/validate")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""{"title":" ","startAt":"2026-01-01T00:00:00Z","endAt":"2026-01-02T00:00:00Z"}""")
                val response = mockMvc.perform(request).andReturn().response

                response.status shouldBe 400
                response.contentAsString shouldBe """{"code":"INVALID_EXHIBITION","field":"title"}"""
                response.getHeader("Cache-Control") shouldBe "no-store"
            }
            it("빠진 쿼리 파라미터와 타입이 틀린 쿼리 파라미터는 400이다") {
                responseOf(get("/probe/size")) shouldBe (400 to """{"code":"INVALID_EXHIBITION"}""")
                responseOf(get("/probe/size?size=abc")) shouldBe (400 to """{"code":"INVALID_EXHIBITION"}""")
            }
            it("받을 수 없는 Accept여도 406과 NOT_ACCEPTABLE 본문을 준다") {
                val request = get("/probe/size?size=1").accept(MediaType.APPLICATION_XML)
                responseOf(request) shouldBe (406 to """{"code":"NOT_ACCEPTABLE"}""")
            }
        }

        describe("503 로그") {
            it("작업명·공개 오류 코드·경로의 ID만 남기고 원인 예외의 스택과 메시지는 남기지 않는다") {
                val logger = LoggerFactory.getLogger(ApiExceptionHandler::class.java) as Logger
                val appender = ListAppender<ILoggingEvent>().also { listAppender ->
                    listAppender.start()
                    logger.addAppender(listAppender)
                }
                val request = mockk<HttpServletRequest>()
                every { request.method } returns "GET"
                every { request.requestURI } returns "/api/v1/display/exhibitions/7"
                try {
                    val response = ApiExceptionHandler().handle(
                        ExhibitionUnavailableException("db password is secret", IllegalStateException("jdbc detail")),
                        request,
                    )

                    response.statusCode.value() shouldBe 503
                    val events = appender.list.filter { event -> event.level == Level.WARN }
                    events shouldHaveSize 1
                    events.single().throwableProxy shouldBe null
                    events.single().formattedMessage shouldContain "EXHIBITION_UNAVAILABLE"
                    events.single().formattedMessage shouldContain "GET /api/v1/display/exhibitions/7"
                    events.single().formattedMessage shouldNotContain "secret"
                } finally {
                    logger.detachAppender(appender)
                }
            }
        }

        describe("예기치 않은 예외") {
            it("500과 INTERNAL_SERVER_ERROR만 주고 원문 메시지는 싣지 않으며 ERROR 로그를 스택과 함께 한 번 남긴다") {
                var result: Pair<Int, String>? = null
                val events = errorEventsWhile { result = responseOf(get("/probe/boom")) }

                result shouldBe (500 to """{"code":"INTERNAL_SERVER_ERROR"}""")
                events shouldHaveSize 1
                events.single().throwableProxy.message shouldBe "jdbc:mysql://secret-host/db"
                events.single().formattedMessage shouldNotContain "secret-host"
            }
            it("클라이언트가 연결을 끊은 오류는 ERROR로 남기지 않는다") {
                errorEventsWhile { responseOf(get("/probe/disconnect")) }.shouldBeEmpty()
            }
        }
    })
