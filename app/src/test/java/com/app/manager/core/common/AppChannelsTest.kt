package com.app.manager.core.common

import com.app.manager.domain.model.AppStatus
import com.app.manager.domain.model.RevancedApp
import org.junit.Assert.*
import org.junit.Test

class AppChannelsTest {
    private fun app(channel: String?, latest: String, patch: String? = null) = RevancedApp(
        packageName = "app.morphe.android.gms", title = "MicroG", latestVersionCode = 2147483647L,
        latestVersionName = latest, currentVersion = null, description = "", iconUrl = "",
        downloadUrl = "https://example.test/app.apk", requiresMicroG = false, index = 1,
        status = AppStatus.NOT_INSTALLED, channel = channel, patchVersion = patch
    )

    @Test fun stableMicrogDoesNotOfferBetaAsUpdate() {
        val stable = app("stable", "8.0.1")
        val beta = app("beta", "8.0.2-dev.11")
        assertFalse(AppChannels.isOtherChannel(stable, AppChannels.installedChannel(stable, "8.0.1", null)))
        assertTrue(AppChannels.isOtherChannel(beta, AppChannels.installedChannel(beta, "8.0.1", null)))
    }

    @Test fun developmentUserReceivesDevelopmentUpdatesNotStableUpdates() {
        val stable = app("stable", "8.0.2")
        val beta = app("beta", "8.0.2-dev.12")
        assertTrue(AppChannels.isOtherChannel(stable, AppChannels.installedChannel(stable, "8.0.2-dev.11", null)))
        assertFalse(AppChannels.isOtherChannel(beta, AppChannels.installedChannel(beta, "8.0.2-dev.11", null)))
        assertTrue(VersionComparator.compare("8.0.2-dev.11", beta.latestVersionName) < 0)
    }

    @Test fun embeddedPatchVersionResolvesSameNumericApkVersion() {
        val beta = app("beta", "21.23.492", "2.9.0-dev.6")
        assertTrue(AppChannels.isOtherChannel(beta, AppChannels.installedChannel(beta, "21.23.492", "2.8.0")))
        assertFalse(AppChannels.isOtherChannel(beta, AppChannels.installedChannel(beta, "21.23.492", "2.9.0-dev.5")))
    }

    @Test fun currentRecordWithoutPatchVersionResolvesMicrogChannel() {
        val beta = app("beta", "8.0.2")
        val record = InstalledBuildRecord(beta.packageName, "stable", "8.0.1", null, 100L)
        assertTrue(AppChannels.isOtherChannel(beta, AppChannels.installedChannel(beta, "8.0.1", null, record, 100L)))
        assertNull(AppChannels.installedChannel(beta, "8.0.1", null, record, 200L))
    }

    @Test fun unknownChannelNeverTriggersAutomaticBetaUpdate() {
        val beta = app("beta", "8.0.2-dev.11")
        assertNull(AppChannels.installedChannel(beta, "8.0.1-abc123", null))
        assertTrue(AppChannels.isOtherChannel(beta, null))
        val unchannelled = app(null, "8.0.2")
        assertFalse(AppChannels.isOtherChannel(unchannelled, AppChannels.installedChannel(unchannelled, "8.0.1-dev.1", null)))
    }

    @Test fun installingBetaOnlyTargetsBetaCard() {
        val stable = app("stable", "8.0.1")
        val beta = app("beta", "8.0.2-dev.11")
        assertFalse(AppChannels.matchesEntry(stable, beta.packageName, beta.entryKey, requireEntryKey = true))
        assertTrue(AppChannels.matchesEntry(beta, beta.packageName, beta.entryKey, requireEntryKey = true))
        assertFalse(AppChannels.matchesEntry(stable, beta.packageName, beta.packageName, requireEntryKey = true))
        assertTrue(AppChannels.matchesEntry(stable, beta.packageName, null, requireEntryKey = false))
    }
}
