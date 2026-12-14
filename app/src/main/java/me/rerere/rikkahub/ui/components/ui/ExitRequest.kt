package me.rerere.rikkahub.ui.components.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** 主线程使用。连续选择只替换目的地，不重启同一次退场动画。 */
internal class ExitRequest(private val scope: CoroutineScope) {
    private var job: Job? = null
    private var pending: (() -> Unit)? = null

    fun submit(exit: suspend () -> Boolean, action: () -> Unit) {
        pending = action
        if (job?.isActive == true) return
        val next = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val closed = exit()
                ensureActive()
                val latest = pending
                pending = null
                job = null
                if (closed) latest?.invoke()
            } finally {
                if (job === coroutineContext[Job]) pending = null
            }
        }
        job = next
        next.start()
    }

    fun cancel() {
        pending = null
        job?.cancel()
    }
}
