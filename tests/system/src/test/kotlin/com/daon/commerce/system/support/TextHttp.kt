package com.daon.commerce.system.support

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

object TextHttp {
    private val httpClient = HttpClient.newHttpClient()

    fun get(url: String, accessToken: String? = null): HttpResult {
        val request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).GET()
        if (accessToken != null) {
            request.header("Authorization", "Bearer $accessToken")
        }
        val response = httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString())
        return HttpResult(status = response.statusCode(), body = response.body())
    }
}
