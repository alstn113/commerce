package com.daon.commerce.display.exhibition.application

import io.mockk.mockk
import org.springframework.transaction.PlatformTransactionManager

fun writeHandlerOf(): ExhibitionWriteHandler {
    return ExhibitionWriteHandler(mockk<PlatformTransactionManager>(relaxed = true))
}
