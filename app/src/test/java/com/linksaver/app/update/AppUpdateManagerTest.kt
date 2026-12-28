package com.linksaver.app.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateManagerTest {
    @Test
    fun newerPatchVersionIsAvailable() {
        assertTrue(AppUpdateManager.isNewerVersion("1.3.2", "1.3.1"))
    }

    @Test
    fun sameVersionDoesNotTriggerUpdate() {
        assertFalse(AppUpdateManager.isNewerVersion("1.3.1", "1.3.1"))
    }

    @Test
    fun olderVersionDoesNotTriggerUpdate() {
        assertFalse(AppUpdateManager.isNewerVersion("1.3.0", "1.3.1"))
    }

    @Test
    fun missingPatchPartIsComparedAsZero() {
        assertTrue(AppUpdateManager.isNewerVersion("1.4", "1.3.9"))
    }

    @Test
    fun versionPrefixIsIgnored() {
        assertFalse(AppUpdateManager.isNewerVersion("v1.3.1", "1.3.1"))
    }
}
