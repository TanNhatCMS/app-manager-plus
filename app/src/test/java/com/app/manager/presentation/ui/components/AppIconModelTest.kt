package com.app.manager.presentation.ui.components

import com.app.manager.R
import com.app.manager.config.Config
import org.junit.Assert.assertEquals
import org.junit.Test

class AppIconModelTest {
    @Test fun modernMicrogUsesBundledOfficialIcon() {
        assertEquals(R.drawable.ic_morphe_microg, appIconModel(Config.MORPHE_MICROG_PACKAGE, ""))
        assertEquals(R.drawable.ic_morphe_microg, appIconModel(Config.MORPHE_MICROG_PACKAGE, "https://example.com/old-icon.png"))
    }

    @Test fun legacyAndOtherAppsKeepTheirOwnCatalogIcon() {
        val url = "https://example.com/icon.png"
        assertEquals(url, appIconModel(Config.LEGACY_MICROG_PACKAGE, url))
        assertEquals(url, appIconModel("app.morphe.android.youtube", url))
        assertEquals(url, appIconModel(null, url))
    }
}
