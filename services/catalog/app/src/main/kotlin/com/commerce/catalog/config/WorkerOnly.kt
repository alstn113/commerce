package com.commerce.catalog.config

import org.springframework.context.annotation.Profile

// 왜: 프로필을 안 주면 전부 뜨고, api와 worker를 함께 줘도 둘 다 뜬다
@Profile("worker | !api")
annotation class WorkerOnly
