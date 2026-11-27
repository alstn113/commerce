package com.daon.commerce.system.support

internal data class LayerSource(
    val module: String,
    val relativePath: String,
    val layer: String,
    val imports: List<String>,
    val text: String,
)
