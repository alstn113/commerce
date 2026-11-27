package com.daon.commerce.system.support.roleprobe

import com.daon.commerce.catalog.config.WorkerOnly
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
@WorkerOnly
class RoleProbeWorker {
    @Scheduled(fixedDelay = 3_600_000)
    fun probe() {
    }
}
