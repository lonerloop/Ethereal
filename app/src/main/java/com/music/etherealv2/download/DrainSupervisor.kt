package com.music.etherealv2.download

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class DrainSupervisor(
    private val scope: CoroutineScope,

    private val hasWork: () -> Boolean,

    private val drainPass: suspend () -> Unit,

    private val reporter: suspend () -> Unit,

    private val stopService: (startId: Int) -> Boolean,

    private val clearNotification: () -> Unit,
) {

    private var drainJob: Job? = null
    private var reporterJob: Job? = null

    private var latestStartId = 0

    val running: Boolean get() = drainJob?.isActive == true

    val reporting: Boolean get() = reporterJob?.isActive == true

    val startId: Int get() = latestStartId

    fun onStartCommand(startId: Int, drain: Boolean = true) {
        latestStartId = startId
        if (!drain || running) return
        begin()
    }

    private fun begin() {

        reporterJob?.cancel()
        reporterJob = scope.launch { reporter() }
        drainJob = scope.launch {
            drainPass()
            finish()
        }
    }

    private fun finish() {
        drainJob = null

        if (hasWork()) {
            begin()
            return
        }
        reporterJob?.cancel()
        reporterJob = null
        clearNotification()

        if (!stopService(latestStartId)) begin()
    }

    fun cancelAll() {
        drainJob?.cancel()
        drainJob = null
        reporterJob?.cancel()
        reporterJob = null
        clearNotification()
        stopService(latestStartId)
    }
}
