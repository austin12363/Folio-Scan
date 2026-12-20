package com.folioscan.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SemVerComparatorTest {

    @Test
    fun comparesCoreVersionsAndOptionalVPrefix() {
        assertTrue(SemVerComparator.isNewer("v1.2.0", "1.0.0"))
        assertTrue(SemVerComparator.isNewer("1.0.10", "1.0.2"))
        assertTrue(SemVerComparator.isNewer("V2.0", "1.9.9"))
        assertFalse(SemVerComparator.isNewer("1.0.0", "v1.0.0"))
        assertFalse(SemVerComparator.isNewer("1.0", "1.0.0"))
        assertEquals(0, SemVerComparator.compare("v1.2", "1.2.0"))
    }

    @Test
    fun prereleaseIsOlderThanFinalRelease() {
        assertTrue(SemVerComparator.isNewer("1.0.0", "1.0.0-beta.1"))
        assertTrue(SemVerComparator.isNewer("1.0.0-beta.2", "1.0.0-beta.1"))
        assertTrue(SemVerComparator.isNewer("1.0.0-beta.1", "1.0.0-alpha.9"))
        assertTrue(SemVerComparator.isNewer("1.0.0-rc.1", "1.0.0-beta.10"))
        assertFalse(SemVerComparator.isNewer("1.0.0-ci.42", "1.0.0"))
    }

    @Test
    fun ignoresBuildMetadataDuringPrecedenceComparison() {
        assertEquals(0, SemVerComparator.compare("1.2.3+build.1", "1.2.3+build.99"))
        assertFalse(SemVerComparator.isNewer("1.2.3+abc", "1.2.3"))
        assertEquals("1.2.3-beta.1", SemVerComparator.normalizeVersion("v1.2.3-beta.1"))
    }
}
