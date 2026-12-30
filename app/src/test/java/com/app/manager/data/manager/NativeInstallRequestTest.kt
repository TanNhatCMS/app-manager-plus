package com.app.manager.data.manager

import org.junit.Assert.*
import org.junit.Test

class NativeInstallRequestTest {
    @Test fun staleCallbackCannotFailNewSamePackageInstall() {
        val old = NativeInstallRequest("app.test", "old")
        val next = NativeInstallRequest("app.test", "new")
        val stale = InstallationResult.Failed("app.test", "ended", requestId = old.id)
        assertTrue(old.accepts(stale))
        assertFalse(next.accepts(stale))
        assertFalse(next.accepts(InstallationResult.Success("app.test", old.id)))
        assertFalse(next.accepts(InstallationResult.PendingUserAction("app.test", old.id)))
        assertTrue(next.accepts(InstallationResult.Success("app.test", next.id)))
    }

    @Test fun missingAndUnrelatedCallbacksAreNotOwnedByCurrentRequest() {
        val current = NativeInstallRequest("app.test", "current")
        assertFalse(current.accepts(InstallationResult.Failed("app.test", "unknown")))
        assertFalse(current.accepts(InstallationResult.Success("app.other", current.id)))
    }
}
