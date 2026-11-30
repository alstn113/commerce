package com.daon.commerce.display.viewing.infra.persistence.repository

import com.daon.commerce.display.viewing.domain.ExhibitionHead
import java.time.Instant

data class HeadReadResult(val head: ExhibitionHead?, val databaseNow: Instant)
