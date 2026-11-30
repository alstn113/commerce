package com.commerce.display.common.presentation.api.exception

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.commerce.display.viewing.application.exception.ExhibitionUnavailableException
import io.kotest.core.spec.style.DescribeSpec
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import jakarta.servlet.http.HttpServletRequest
import org.slf4j.LoggerFactory

class ApiExceptionHandlerTest :
    DescribeSpec({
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
    })
