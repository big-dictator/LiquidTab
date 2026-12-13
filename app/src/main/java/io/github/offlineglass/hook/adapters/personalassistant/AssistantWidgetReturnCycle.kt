package io.github.offlineglass.hook.adapters.personalassistant

/** Serializes the task-bound callbacks without making the window manager wait for a View draw. */
internal class AssistantWidgetReturnCycle {
    class Request {
        val desktopToken = System.nanoTime()
    }

    private var activeRequest: Request? = null
    private var disposed = false

    @Synchronized
    fun request(schedule: (Request) -> Unit): Boolean {
        if (disposed) return false
        if (activeRequest == null) {
            val request = Request()
            activeRequest = request
            schedule(request)
        }
        return true
    }

    @Synchronized
    fun active(): Request? = activeRequest

    @Synchronized
    fun finish(expected: Request): Boolean {
        if (activeRequest !== expected) return false
        activeRequest = null
        return true
    }

    @Synchronized
    fun dispose(): Request? {
        disposed = true
        return activeRequest.also { activeRequest = null }
    }
}
