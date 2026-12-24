package io.arkitik.travako.engine.loop

/** Lets the facade and the worker pool wake the poller at once (a new job, a resume, a free worker). */
internal class PollWakeup {
    @Volatile
    private var handle: LoopHandle? = null

    fun attach(handle: LoopHandle) {
        this.handle = handle
    }

    fun wake() {
        handle?.wake()
    }
}
