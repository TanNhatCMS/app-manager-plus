package com.app.manager.core.common

/** Main-thread queue with identity-based settlement; UI status is never a completion signal. */
class SequentialInstallQueue<T : Any> {
    private val pending = mutableListOf<T>()
    var active: T? = null
        private set
    val size: Int get() = pending.size

    fun any(predicate: (T) -> Boolean) = pending.any(predicate)
    fun add(item: T) { pending.add(item) }
    fun removeAll(predicate: (T) -> Boolean) {
        pending.removeAll { it !== active && predicate(it) }
    }
    fun startNext(): T? {
        if (active != null) return null
        return pending.firstOrNull()?.also { active = it }
    }
    fun finish(attempt: T): Boolean {
        if (active !== attempt) return false
        pending.removeAll { it === attempt }
        active = null
        return true
    }
    fun clear() {
        pending.clear()
        active = null
    }
}
