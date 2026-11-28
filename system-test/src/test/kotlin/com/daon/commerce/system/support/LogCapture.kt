package com.daon.commerce.system.support

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import org.slf4j.LoggerFactory

class LogCapture(loggerType: Class<*>) : AutoCloseable {
    private val logger = LoggerFactory.getLogger(loggerType) as Logger
    private val appender = ListAppender<ILoggingEvent>().also { listAppender ->
        listAppender.start()
        logger.addAppender(listAppender)
    }

    val infos: List<String>
        get() {
            return appender.list
                .filter { event -> event.level == Level.INFO }
                .map { event -> event.formattedMessage }
        }

    val warnings: List<String>
        get() {
            return appender.list
                .filter { event -> event.level == Level.WARN }
                .map { event -> event.formattedMessage }
        }

    val errors: List<String>
        get() {
            return appender.list
                .filter { event -> event.level == Level.ERROR }
                .map { event -> event.formattedMessage }
        }

    override fun close() {
        logger.detachAppender(appender)
    }
}
