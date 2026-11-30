package com.commerce.display.viewing.infra.persistence.repository

import com.commerce.display.viewing.domain.ExhibitionHead
import java.time.Instant

data class HeadReadResult(val head: ExhibitionHead?, val databaseNow: Instant)
