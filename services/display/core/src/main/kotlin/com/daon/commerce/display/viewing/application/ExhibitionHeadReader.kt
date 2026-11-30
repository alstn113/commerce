package com.daon.commerce.display.viewing.application

import com.daon.commerce.display.viewing.domain.HeadReading

interface ExhibitionHeadReader {
    fun read(exhibitionId: Long): HeadReading

    fun readFresh(exhibitionId: Long): HeadReading
}
