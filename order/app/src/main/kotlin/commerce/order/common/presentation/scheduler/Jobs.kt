package commerce.order.common.presentation.scheduler

import commerce.order.cancel.application.CancelHeldOrdersService
import commerce.order.common.application.port.JobLockPort
import commerce.order.order.application.ExpireUnpaidOrdersService
import commerce.order.outbox.application.PurgeOrderEventsService
import commerce.order.outbox.application.RelayCouponCommandsService
import commerce.order.outbox.application.RelayOrderEventsService
import commerce.order.reconciliation.application.ReconcilePaymentsService
import commerce.order.reconciliation.application.ReconcileSettlementsService
import commerce.order.reconciliation.application.ReconcileTransactionsService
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
    private val lock: JobLockPort,
    @Value("\${commerce.relay-workers:1}") private val workers: Int,
) {
    private val pool = Executors.newFixedThreadPool(workers)

    /** 밀려 있으면 비울 때까지. SKIP LOCKED라 작업자를 늘려도 같은 행을 두 번 보내지 않습니다. */
    @Scheduled(fixedDelay = 1000) fun relay() {
        (1..workers).map { pool.submit { while (relayCouponCommands() == 20) kotlin.Unit } }.forEach { it.get() }
    }
    @Scheduled(fixedDelay = 500) fun events() { while (relayOrderEvents() == 50) kotlin.Unit }
    // 아래는 인스턴스 중 한 대만: 릴레이와 달리 행을 임대로 나눠 집지 않아, 모두 돌면 같은 일을 N번 하고 대사 기록·경보도 N벌이 됩니다.
    @Scheduled(fixedDelay = 3_600_000) fun purge() = alone("purge") { while (purgeOrderEvents() == 1000) kotlin.Unit } // 1000줄씩, 남으면 계속
    @Scheduled(fixedDelay = 10_000) fun expire() = alone("expire") { while (expireUnpaidOrders() > 0) kotlin.Unit } // 한 번에 500건씩, 줄어드는 동안 계속
    @Scheduled(fixedDelay = 10_000) fun reconcile() = alone("reconcile") {
        // 200건씩, 밀려 있으면 이어서(한 번만 돌면 초당 20건 상한). 다만 한 번에 최대 10바퀴: 결과 반영이 계속 실패하면
        // 같은 200건을 다시 집어 끝나지 않을 수 있으니 다음 회차(10초 뒤)로 넘깁니다.
        var rounds = 0
        while (rounds++ < 10 && reconcilePayments() == 200) kotlin.Unit
    }
    @Scheduled(fixedDelay = 10_000) fun hold() = alone("hold") { cancelHeldOrders() }

    /** 거래 대사: 10분마다. 구간은 서비스가 정합니다(보통 최근 2시간, 밀렸으면 지난 회차 끝부터). */
    @Scheduled(fixedDelay = 600_000) fun reconcile10m() = alone("reconcile-transactions") { reconcileTransactions() }

    /** 정산 대사: 정산은 결제 다음 날부터 조회되므로 매일 아침. 최근 31일 중 끝나지 않은 날(놓친 날·실패한 날·PG 미준비)을 모두 다시 봄. */
    @Scheduled(cron = "0 0 7 * * *", zone = "Asia/Seoul") fun settle() = alone("reconcile-settlements") { reconcileSettlements() }

    private fun alone(name: String, block: () -> Unit) { lock.runAlone("order-job:$name", block) }
}
