package com.enhancedbass.app.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateManagerTest {
    @Test
    fun dottedVersionsCompareNumerically() {
        assertTrue(UpdateManager.isNewer("0.3.0", "0.2.1"))
        assertTrue(UpdateManager.isNewer("0.10.0", "0.9.9"))
        assertTrue(UpdateManager.isNewer("1.0", "0.99.99"))
        assertFalse(UpdateManager.isNewer("0.2.1", "0.2.1"))
        assertFalse(UpdateManager.isNewer("0.2.0", "0.2.1"))
    }
}
