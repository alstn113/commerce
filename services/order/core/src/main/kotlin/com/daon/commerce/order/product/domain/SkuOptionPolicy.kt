package com.daon.commerce.order.product.domain

object SkuOptionPolicy {
    fun normalize(value: String?): String {
        return value?.trim().orEmpty()
    }

    fun isValidAxisNames(normalizedNames: List<String>): Boolean {
        return normalizedNames.size <= Product.MAX_OPTION_AXES &&
            normalizedNames.all { name -> name.isNotEmpty() && name.length <= Product.MAX_OPTION_NAME_LENGTH }
    }

    fun isValid(optionNames: List<String>, firstOptionValue: String, secondOptionValue: String): Boolean {
        val values = listOf(firstOptionValue, secondOptionValue)
        return values.withIndex().all { (index, value) ->
            val withinLength = value.length <= Sku.MAX_OPTION_VALUE_LENGTH && value.none { char -> char.isISOControl() }
            withinLength && value.isNotEmpty() == (index < optionNames.size)
        }
    }
}
