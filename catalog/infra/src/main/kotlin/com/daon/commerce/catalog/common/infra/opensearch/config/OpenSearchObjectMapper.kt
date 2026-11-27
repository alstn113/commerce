package com.daon.commerce.catalog.common.infra.opensearch.config

import com.fasterxml.jackson.annotation.JsonInclude
import tools.jackson.databind.DeserializationFeature
import tools.jackson.databind.ObjectMapper
import tools.jackson.databind.SerializationFeature
import tools.jackson.databind.introspect.DefaultAccessorNamingStrategy
import tools.jackson.module.kotlin.jacksonMapperBuilder

fun openSearchObjectMapper(): ObjectMapper {
    return jacksonMapperBuilder()
        .configure(SerializationFeature.INDENT_OUTPUT, false)
        .accessorNaming(DefaultAccessorNamingStrategy.Provider().withFirstCharAcceptance(true, true))
        .configure(DeserializationFeature.FAIL_ON_TRAILING_TOKENS, false)
        .changeDefaultPropertyInclusion { value -> value.withValueInclusion(JsonInclude.Include.NON_NULL) }
        .changeDefaultPropertyInclusion { value -> value.withContentInclusion(JsonInclude.Include.NON_NULL) }
        .build()
}
