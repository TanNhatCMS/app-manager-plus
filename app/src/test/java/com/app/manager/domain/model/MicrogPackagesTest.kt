package com.app.manager.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MicrogPackagesTest {
    @Test
    fun `major version determines package family`() {
        assertEquals(MicrogPackages.LEGACY, MicrogPackages.forRelease("7.6.2"))
        assertEquals(MicrogPackages.MORPHE, MicrogPackages.forRelease("8.0.1"))
        assertEquals(MicrogPackages.MORPHE, MicrogPackages.forRelease("8.0.2-dev.11"))
        assertNotEquals(MicrogPackages.LEGACY, MicrogPackages.MORPHE)
    }

    @Test
    fun `both installed generations are recognized independently`() {
        val legacyOnly = setOf(MicrogPackages.LEGACY)
        val modernOnly = setOf(MicrogPackages.MORPHE)
        val both = legacyOnly + modernOnly
        assertEquals(modernOnly, MicrogPackages.missing { it in legacyOnly })
        assertEquals(legacyOnly, MicrogPackages.missing { it in modernOnly })
        assertEquals(emptySet<String>(), MicrogPackages.missing { it in both })
        assertEquals(both, MicrogPackages.missing { false })
    }

    @Test
    fun `official patches use new package starting at 2 8 0 dev 5`() {
        assertEquals(MicrogPackages.LEGACY, MicrogPackages.requiredPackage(true, null, "morphe", "2.8.0-dev.4"))
        assertEquals(MicrogPackages.MORPHE, MicrogPackages.requiredPackage(true, null, "morphe", "2.8.0-dev.5"))
        assertEquals(MicrogPackages.MORPHE, MicrogPackages.requiredPackage(true, null, "morphe", "2.8.0"))
        assertEquals(MicrogPackages.MORPHE, MicrogPackages.requiredPackage(true, null, "morphe", "2.9.0-dev.6"))
    }

    @Test
    fun `legacy third party dependency remains separate and explicit metadata wins`() {
        assertEquals(MicrogPackages.LEGACY, MicrogPackages.requiredPackage(true, null, "other", "9.0.0"))
        assertEquals(MicrogPackages.MORPHE, MicrogPackages.requiredPackage(true, MicrogPackages.MORPHE, "other", null))
        assertEquals(MicrogPackages.LEGACY, MicrogPackages.requiredPackage(true, MicrogPackages.LEGACY, "morphe", "2.9.0"))
        assertNull(MicrogPackages.requiredPackage(false, null, "morphe", "2.9.0"))
    }
}
