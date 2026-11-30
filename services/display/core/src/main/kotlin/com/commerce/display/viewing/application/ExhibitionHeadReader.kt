package com.commerce.display.viewing.application

import com.commerce.display.viewing.domain.HeadReading

interface ExhibitionHeadReader {
    fun read(exhibitionId: Long): HeadReading

    fun readFresh(exhibitionId: Long): HeadReading
}
