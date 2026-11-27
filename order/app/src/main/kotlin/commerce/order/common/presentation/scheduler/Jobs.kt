package commerce.order.common.presentation.scheduler

import commerce.order.cancel.application.CancelHeldOrdersService
import commerce.order.common.application.port.JobLockPort
import commerce.order.order.application.ExpireUnpaidOrdersService
import commerce.order.outbox.application.PurgeOrderEventsService
import commerce.order.outbox.application.RelayOrderEventsService
import commerce.order.payment.application.RelayCouponCommandsService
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
    private val relayCouponCommandsService: RelayCouponCommandsService,
    private val relayOrderEventsService: RelayOrderEventsService,
    private val purgeOrderEventsService: PurgeOrderEventsService,
    private val expireUnpaidOrdersService: ExpireUnpaidOrdersService,
    private val reconcilePaymentsService: ReconcilePaymentsService,
    private val cancelHeldOrdersService: CancelHeldOrdersService,
    private val reconcileTransactionsService: ReconcileTransactionsService,
    private val reconcileSettlementsService: ReconcileSettlementsService,
    private val jobLockPort: JobLockPort,
    @Value("\${commerce.relay-workers:1}") private val relayWorkers: Int,
) {
    private val relayPool = Executors.newFixedThreadPool(relayWorkers)

    @Scheduled(fixedDelay = 1000)
    fun relay() {
        (1..relayWorkers)
            .map { relayPool.submit { drainCouponCommands() } }
            .forEach { future -> future.get() }
    }

    @Scheduled(fixedDelay = 500)
    fun events() {
        do {
            val relayed = relayOrderEventsService()
        } while (relayed == RelayOrderEventsService.BATCH_SIZE)
    }

    @Scheduled(fixedDelay = 3_600_000)
    fun purge() {
        alone("purge") {
            do {
                val purged = purgeOrderEventsService()
            } while (purged == PurgeOrderEventsService.BATCH_SIZE)
        }
    }

    @Scheduled(fixedDelay = 10_000)
    fun expire() {
        alone("expire") {
            do {
                val expired = expireUnpaidOrdersService()
            } while (expired > 0)
        }
    }

    @Scheduled(fixedDelay = 10_000)
    fun reconcile() {
        alone("reconcile") {
            var rounds = 0
            while (rounds < MAX_RECONCILE_ROUNDS) {
                rounds++
                if (reconcilePaymentsService() != RECONCILE_BATCH_SIZE) {
                    break
                }
            }
        }
    }

    @Scheduled(fixedDelay = 10_000)
    fun hold() {
        alone("hold") {
            cancelHeldOrdersService()
        }
    }

    @Scheduled(fixedDelay = 600_000)
    fun reconcile10m() {
        alone("reconcile-transactions") {
            reconcileTransactionsService()
        }
    }

    @Scheduled(cron = "0 0 7 * * *", zone = "Asia/Seoul")
    fun settle() {
        alone("reconcile-settlements") {
            reconcileSettlementsService()
        }
    }

    private fun drainCouponCommands() {
        do {
            val relayed = relayCouponCommandsService()
        } while (relayed == RelayCouponCommandsService.BATCH_SIZE)
    }

    private fun alone(
        name: String,
        block: () -> Unit,
    ) {
        jobLockPort.runAlone(
            name = "order-job:$name",
            block = block,
        )
    }

    companion object {
        const val MAX_RECONCILE_ROUNDS = 10
        const val RECONCILE_BATCH_SIZE = 200
    }
}
