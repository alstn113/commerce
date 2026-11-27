package com.daon.commerce.catalog.ranking.application

import com.daon.commerce.catalog.ranking.application.port.RankingBucketRepository
import com.daon.commerce.catalog.ranking.domain.RankedProduct
import com.daon.commerce.order.cancel.application.dto.CancelOrderCommand
import com.daon.commerce.order.common.domain.CancelFault
import com.daon.commerce.system.support.AbstractIntegrationTest
import com.daon.commerce.system.support.RankingEnv
import com.daon.commerce.system.support.RankingScores
import com.daon.commerce.system.support.TestClock
import com.daon.commerce.system.support.toTimestamp
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

class ApplyOrderEventServiceIT : AbstractIntegrationTest() {
    private val rankingPolicy: RankingPolicy
        get() {
            return RankingEnv.app.getBean(RankingPolicy::class.java)
        }

    @BeforeEach
    fun prepareRanking() {
        RankingEnv.app
        RankingEnv.orderStub.reset()
        RankingEnv.flushRedis()
    }

    @Test
    fun `주문 흐름에서 나온 사건을 반영한 상품별 점수와 TOP 집합은 DB 집계와 버킷마다 정확히 같다`() {
        val first = product(10_000)
        val second = product(20_000)
        val third = product(30_000)
        val firstOrder = orderOf(1, first to 3, second to 1)
        pay(orderId = firstOrder, userId = 1)
        val cancelledOrder = orderOf(4, second to 2)
        pay(orderId = cancelledOrder, userId = 4)
        TestClock.advance(Duration.ofHours(2))
        val secondOrder = orderOf(2, first to 2)
        pay(orderId = secondOrder, userId = 2)
        val thirdOrder = orderOf(3, third to 4)
        pay(orderId = thirdOrder, userId = 3)
        TestClock.advance(Duration.ofHours(1))
        cancelOrderService(
            CancelOrderCommand(
                orderId = firstOrder,
                userId = 1,
                quantities = mapOf(units(firstOrder).first().itemId to 1),
                fault = CancelFault.CUSTOMER,
            ),
        )
        cancelOrderService(
            CancelOrderCommand(
                orderId = cancelledOrder,
                userId = 4,
                quantities = null,
                fault = CancelFault.CUSTOMER,
            ),
        )
        relayAllOrderEvents()

        val truth = salesInDatabase()
        truth.values.flatMap { bucket -> bucket.values }.sum() shouldBe 9L
        eventually {
            rankingPolicy.window.bucketsAt(TestClock.instant()).forEach { bucket ->
                RankingScores.inBucket(bucket).filterValues { score -> score != 0L } shouldBe
                    (truth[bucket] ?: emptyMap())
            }
        }
        val topProductIds = RankingEnv.app
            .getBean(RankingBucketRepository::class.java)
            .topCandidates(rankingPolicy.window.bucketsAt(TestClock.instant()), 10)
        topProductIds.associate { candidate -> candidate.productId to candidate.score } shouldBe
            mapOf(first to 4L, second to 1L, third to 4L)
        topProductIds
            .sortedWith(compareByDescending<RankedProduct> { candidate -> candidate.score }.thenBy { it.productId })
            .map { candidate -> candidate.productId } shouldBe listOf(first, third, second)
    }

    private fun relayAllOrderEvents() {
        repeat(RELAY_ROUNDS) {
            if (relayOrderEventsService() == 0) {
                return
            }
        }
        error("주문 사건 outbox를 ${RELAY_ROUNDS}바퀴 안에 비우지 못함")
    }

    private fun salesInDatabase(): Map<Long, Map<Long, Long>> {
        val window = rankingPolicy.window
        val from: Instant = window.startOf(window.bucketsAt(TestClock.instant()).first())
        val to: Instant = window.endOf(window.bucketsAt(TestClock.instant()).last())
        val rows = orderDatabase
            .sql(
                """
                SELECT a.approved_at, u.product_id, COUNT(*)
                FROM order_units u
                JOIN orders o ON o.id = u.order_id
                JOIN payment_attempts a ON a.id = o.active_attempt_id
                WHERE o.status IN ('PAID', 'HOLD')
                  AND u.canceled_at IS NULL
                  AND a.approved_at >= ?
                  AND a.approved_at < ?
                GROUP BY a.approved_at, u.product_id
                """.trimIndent(),
            ).params(from.toTimestamp(), to.toTimestamp())
            .query { resultSet, _ ->
                Triple(resultSet.getTimestamp(1).toInstant(), resultSet.getLong(2), resultSet.getLong(3))
            }.list()
        return rows
            .groupBy { row -> window.bucketOf(row.first) }
            .mapValues { (_, bucketRows) ->
                bucketRows
                    .groupBy { row -> row.second }
                    .mapValues { (_, productRows) -> productRows.sumOf { row -> row.third } }
            }
    }

    companion object {
        private const val RELAY_ROUNDS = 20
    }
}
