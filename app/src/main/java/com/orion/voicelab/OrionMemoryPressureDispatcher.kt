package com.orion.voicelab

import java.util.concurrent.CopyOnWriteArrayList

/**
 * Process-local fan-out for Android memory callbacks. Subscribers must close their registration
 * when their lifecycle ends so the application does not retain UI owners.
 */
object OrionMemoryPressureDispatcher {
    private val listeners = CopyOnWriteArrayList<(Int) -> Unit>()

    fun register(listener: (Int) -> Unit): AutoCloseable {
        listeners.add(listener)
        return AutoCloseable { listeners.remove(listener) }
    }

    fun dispatch(trimLevel: Int) {
        listeners.forEach { listener ->
            runCatching { listener(trimLevel) }
        }
    }
}
