package com.daon.commerce.display.exhibition.application.dto

import java.time.Instant

data class CreateExhibitionCommand(val title: String, val startAt: Instant, val endAt: Instant)
