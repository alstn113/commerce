package com.daon.commerce.catalog.ranking.application

import com.daon.commerce.catalog.ranking.domain.PopularSnapshot

interface PopularSnapshotReader {
    fun current(): PopularSnapshot?
}
