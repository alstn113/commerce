package commerce.order.presentation

import commerce.order.application.CancelHeldOrdersService
import commerce.order.application.ExpireUnpaidOrdersService
import commerce.order.application.PurgeOrderEventsService
import commerce.order.application.ReconcilePaymentsService
import commerce.order.application.RelayCouponCommandsService
import commerce.order.application.RelayOrderEventsService
import commerce.order.application.ReconcileSettlementsService
import commerce.order.application.ReconcileTransactionsService
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.util.concurrent.Executors

@Component
@EnableScheduling
@ConditionalOnProperty("commerce.jobs-enabled", havingValue = "true")
class Jobs(
    private val relayCouponCommands: RelayCouponCommandsService,
    private val relayOrderEvents: RelayOrderEventsService,
    private val purgeOrderEvents: PurgeOrderEventsService,
    private val expireUnpaidOrders: ExpireUnpaidOrdersService,
    private val reconcilePayments: ReconcilePaymentsService,
    private val cancelHeldOrders: CancelHeldOrdersService,
    private val reconcileTransactions: ReconcileTransactionsService,
    private val reconcileSettlements: ReconcileSettlementsService,
    private val clock: java.time.Clock,
    @Value("\${commerce.relay-workers:1}") private val workers: Int,
) {
    private val pool = Executors.newFixedThreadPool(workers)

    /** 밀려 있으면 비울 때까지. SKIP LOCKED라 작업자를 늘려도 같은 행을 두 번 보내지 않습니다. */
    @Scheduled(fixedDelay = 1000) fun relay() {
        (1..workers).map { pool.submit { while (relayCouponCommands() == 20) kotlin.Unit } }.forEach { it.get() }
    }
    @Scheduled(fixedDelay = 500) fun events() { while (relayOrderEvents() == 50) kotlin.Unit }
    @Scheduled(fixedDelay = 3_600_000) fun purge() { purgeOrderEvents() }
    @Scheduled(fixedDelay = 10_000) fun expire() { expireUnpaidOrders() }
    @Scheduled(fixedDelay = 10_000) fun reconcile() { reconcilePayments() }
    @Scheduled(fixedDelay = 10_000) fun hold() { cancelHeldOrders() }

    /** 거래 대사: 10분마다 최근 2시간을 겹쳐서(늦게 온 거래도 다음 회차가 잡음). 일치하면 아무것도 안 하므로 겹쳐도 안전. */
    @Scheduled(fixedDelay = 600_000) fun reconcile10m() {
        val now = clock.instant()
        reconcileTransactions(now.minus(java.time.Duration.ofHours(2)), now)
    }

    /** 정산 대사: 정산은 결제 다음 날부터 조회되므로 매일 아침 어제 것을 봅니다. */
    @Scheduled(cron = "0 0 7 * * *", zone = "Asia/Seoul") fun settle() {
        reconcileSettlements(java.time.LocalDate.now(clock.withZone(java.time.ZoneId.of("Asia/Seoul"))).minusDays(1))
    }
}
