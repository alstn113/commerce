package com.daon.commerce.display.viewing.application.port

import com.daon.commerce.display.viewing.domain.HeadReading

interface ExhibitionHeadPort {
    fun read(exhibitionId: Long): HeadReading
}
