package com.commerce.display.viewing.application.exception

import com.commerce.display.common.application.exception.BaseException

class SnapshotTooLargeException(exhibitionId: Long, bytes: Int) :
    BaseException("exhibition $exhibitionId snapshot is $bytes bytes")
