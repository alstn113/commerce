package commerce.order.presentation

import commerce.order.application.CancelHeldOrdersService
import commerce.order.application.ExpireUnpaidOrdersService
import commerce.order.application.PurgeOrderEventsService
import commerce.order.application.ReconcilePaymentsService
import commerce.order.application.RelayCouponCommandsService
import commerce.order.application.RelayOrderEventsService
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
}
