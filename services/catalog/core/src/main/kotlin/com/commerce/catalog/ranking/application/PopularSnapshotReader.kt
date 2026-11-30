package com.commerce.catalog.ranking.application

import com.commerce.catalog.ranking.domain.PopularSnapshot

interface PopularSnapshotReader {
    fun current(): PopularSnapshot?
}
