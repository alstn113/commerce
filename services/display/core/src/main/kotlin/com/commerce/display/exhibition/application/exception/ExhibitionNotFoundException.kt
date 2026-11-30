package com.commerce.display.exhibition.application.exception

import com.commerce.display.common.application.exception.BaseException

class ExhibitionNotFoundException(exhibitionId: Long) : BaseException("exhibition $exhibitionId not found")
