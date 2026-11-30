package com.daon.commerce.catalog.indexing.presentation.scheduler

import com.daon.commerce.catalog.indexing.application.BootstrapReindexService
import com.daon.commerce.catalog.indexing.application.dto.ReindexProductsResult
import com.daon.commerce.catalog.indexing.application.exception.IndexUnavailableException
import com.daon.commerce.catalog.indexing.application.exception.ReindexAlreadyRunningException
import io.kotest.core.spec.style.DescribeSpec
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify

class BootstrapReindexSchedulerTest :
    DescribeSpec({
        describe("부트스트랩 재색인 스케줄러") {
            it("재색인을 했거나 할 필요가 없으면 조용히 끝난다") {
                val bootstrapReindexService = mockk<BootstrapReindexService>()
                every { bootstrapReindexService() } returnsMany
                    listOf(
                        ReindexProductsResult(indexName = "products-v1", scanned = 3, previousIndexName = null),
                        null,
                    )
                val scheduler = BootstrapReindexScheduler(bootstrapReindexService)

                scheduler.run()
                scheduler.run()

                verify(exactly = 2) { bootstrapReindexService() }
            }

            it("다른 재색인이 돌고 있거나 실패해도 예외를 밖으로 내보내지 않고 다음 주기에 다시 시도한다") {
                val bootstrapReindexService = mockk<BootstrapReindexService>()
                val scheduler = BootstrapReindexScheduler(bootstrapReindexService)

                every { bootstrapReindexService() } throws ReindexAlreadyRunningException("another one runs")
                scheduler.run()
                every { bootstrapReindexService() } throws IndexUnavailableException("opensearch is down")
                scheduler.run()
                every { bootstrapReindexService() } returns null
                scheduler.run()

                verify(exactly = 3) { bootstrapReindexService() }
            }
        }
    })
