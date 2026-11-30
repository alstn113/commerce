package com.daon.commerce.order.ordering.presentation.api

import com.daon.commerce.order.config.ApiOnly
import com.daon.commerce.order.ordering.application.ListProductSalesService
import com.daon.commerce.order.ordering.application.ListTopProductSalesService
import com.daon.commerce.order.ordering.presentation.api.dto.ProductSalesParams
import com.daon.commerce.order.ordering.presentation.api.dto.ProductSalesResponse
import com.daon.commerce.order.ordering.presentation.api.dto.TopProductSalesParams
import com.daon.commerce.order.ordering.presentation.api.dto.TopProductSalesResponse
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@ApiOnly
class InternalProductSalesController(
    private val listProductSalesService: ListProductSalesService,
    private val listTopProductSalesService: ListTopProductSalesService,
) {
    @GetMapping("/internal/product-sales")
    fun list(params: ProductSalesParams): ProductSalesResponse {
        val query = params.toQuery()
        val result = listProductSalesService(query)
        return ProductSalesResponse.from(result)
    }

    @GetMapping("/internal/product-sales/top")
    fun top(params: TopProductSalesParams): TopProductSalesResponse {
        val query = params.toQuery()
        val result = listTopProductSalesService(query)
        return TopProductSalesResponse.from(result)
    }
}
