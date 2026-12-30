package com.app.manager.core.common

import org.junit.Assert.*
import org.junit.Test

class SequentialInstallQueueTest {
    private data class Entry(val packageName: String)

    @Test fun broadcastCompletesOnlyTheActiveAttempt() {
        val queue = SequentialInstallQueue<Entry>()
        val a = Entry("a")
        val b = Entry("b")
        queue.add(a)
        queue.add(b)
        assertSame(a, queue.startNext())
        assertNull(queue.startNext())
        assertFalse(queue.finish(b))
        assertTrue(queue.finish(a))
        assertSame(b, queue.startNext())
        assertFalse(queue.finish(a))
        assertSame(b, queue.active)
        assertTrue(queue.finish(b))
        assertNull(queue.startNext())
    }

    @Test fun staleSamePackageAttemptCannotAdvanceQueue() {
        val queue = SequentialInstallQueue<Entry>()
        val old = Entry("a")
        val retry = Entry("a")
        queue.add(old)
        assertSame(old, queue.startNext())
        assertTrue(queue.finish(old))
        queue.add(retry)
        assertSame(retry, queue.startNext())
        assertFalse(queue.finish(old))
        assertSame(retry, queue.active)
    }

    @Test fun cleanupCannotRemoveTheActiveAttempt() {
        val queue = SequentialInstallQueue<Entry>()
        val a = Entry("a")
        val b = Entry("b")
        queue.add(a)
        queue.add(b)
        queue.startNext()
        queue.removeAll { it.packageName == "a" }
        assertEquals(2, queue.size)
        assertTrue(queue.finish(a))
        assertSame(b, queue.startNext())
    }
}
