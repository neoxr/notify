package com.neoxr.notify.server

import kotlinx.coroutines.flow.MutableStateFlow

object ServerState {
    val running = MutableStateFlow(false)
    val port = MutableStateFlow(8080)
    val error = MutableStateFlow<String?>(null)
}
