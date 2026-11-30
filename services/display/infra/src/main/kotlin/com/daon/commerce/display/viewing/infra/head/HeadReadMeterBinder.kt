package com.daon.commerce.display.viewing.infra.head

import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.Timer
import io.micrometer.core.instrument.binder.MeterBinder
import org.springframework.stereotype.Component
import java.time.Duration
import java.util.concurrent.TimeUnit

@Component
class HeadReadMeterBinder : MeterBinder {
    @Volatile private var timer: Timer? = null

    override fun bindTo(registry: MeterRegistry) {
        timer = Timer
            .builder("display.head.read")
            .description("display_db에서 지면 머리를 읽는 데 걸린 시간")
            .publishPercentileHistogram()
            .minimumExpectedValue(Duration.ofMillis(1))
            .maximumExpectedValue(Duration.ofSeconds(1))
            .register(registry)
    }

    fun record(nanos: Long) {
        timer?.record(nanos, TimeUnit.NANOSECONDS)
    }
}
