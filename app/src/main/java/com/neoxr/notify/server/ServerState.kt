package com.neoxr.notify.server

import kotlinx.coroutines.flow.MutableStateFlow

object ServerState {
    val running = MutableStateFlow(false)
    val port = MutableStateFlow(8080)
    val error = MutableStateFlow<String?>(null)
    val requests = MutableStateFlow(0)
    val lastAt = MutableStateFlow<Long?>(null)
    val lastTitle = MutableStateFlow<String?>(null)
    val lastMessage = MutableStateFlow<String?>(null)
}
