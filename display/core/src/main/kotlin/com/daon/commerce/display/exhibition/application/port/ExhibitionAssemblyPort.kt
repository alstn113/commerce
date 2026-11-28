package com.daon.commerce.display.exhibition.application.port

import com.daon.commerce.display.exhibition.domain.Exhibition

interface ExhibitionAssemblyPort {
    fun check(exhibition: Exhibition): Int

    fun storeChecked(exhibitionId: Long, checkedVersion: Long, newVersion: Long)

    fun refresh(exhibitionId: Long, version: Long)
}
