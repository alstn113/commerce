package com.commerce.order.outbox.application

import java.time.Duration

data class RelayPolicy(val lease: Duration)
