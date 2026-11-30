package com.commerce.order.ordering.application.dto

data class PlaceOrderCommand(val userId: Long, val skuIds: Set<Long>)
