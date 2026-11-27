package com.daon.commerce.catalog.ranking.application.port

import com.daon.commerce.catalog.ranking.domain.PopularSnapshot

interface PopularSnapshotPort {
    fun current(): PopularSnapshot?
}
