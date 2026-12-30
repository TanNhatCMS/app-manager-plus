package com.app.manager.core.common

import com.app.manager.domain.model.AppStatus
import com.app.manager.domain.model.RevancedApp
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateCandidatesTest {
    @Test fun backgroundCheckWaitsForDataAndExcludesOtherChannels() = runBlocking {
        val stable = RevancedApp("app.test", "Stable", 1L, "8.0.2", "8.0.1",
            "", "", "https://example.test/stable.apk", false, 1, AppStatus.UPDATE_AVAILABLE,
            vendor = "morphe", channel = "stable")
        val beta = stable.copy(title = "Beta", channel = "beta", index = 2,
            latestVersionName = "8.0.3-dev.1", status = AppStatus.OTHER_CHANNEL)
        val upToDate = stable.copy(packageName = "app.other", status = AppStatus.UP_TO_DATE)
        val flow = flowOf(Result.Loading, Result.Success(listOf(stable, beta, upToDate)))
        assertEquals(listOf(stable), UpdateCandidates.from(flow, showBeta = true))
    }
}
