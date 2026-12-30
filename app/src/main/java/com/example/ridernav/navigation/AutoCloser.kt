package com.example.ridernav.navigation

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Runs [close] once, [delayMillis] after [schedule], unless [cancel] comes first. Used to close the
 * trip a few seconds after arriving, so the rider never has to press ✕ with gloves on.
 */
class AutoCloser(private val scope: CoroutineScope, private val delayMillis: Long, private val close: () -> Unit) {
    private var job: Job? = null

    val pending: Boolean get() = job?.isActive == true

    fun schedule() {
        job?.cancel()
        job = scope.launch {
            delay(delayMillis)
            job = null
            close()
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }
}
