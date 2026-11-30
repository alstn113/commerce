package com.commerce.system.support.roleprobe

import com.commerce.catalog.config.WorkerOnly
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
class RoleProbeWorker {
    @Scheduled(fixedDelay = 3_600_000)
    fun probe() {
    }
}
