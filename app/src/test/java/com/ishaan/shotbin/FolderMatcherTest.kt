package com.ishaan.shotbin

import com.ishaan.shotbin.domain.FolderMatcher
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolderMatcherTest {

    @Test
    fun `matches standard and OEM screenshot folders`() {
        assertTrue(FolderMatcher.isScreenshot("Pictures/Screenshots/", "Screenshot_2026.png"))
        assertTrue(FolderMatcher.isScreenshot("DCIM/Screenshots/", "IMG_001.png"))
        assertTrue(FolderMatcher.isScreenshot("MIUI/Screenshots/", "cap.jpg"))
        assertTrue(FolderMatcher.isScreenshot("Pictures/Other/", "Screenshot_20261205.png"))
    }

    @Test
    fun `ignores ordinary camera photos unless folder explicitly added`() {
        assertFalse(FolderMatcher.isScreenshot("DCIM/Camera/", "PXL_20261205_120000.jpg"))
        assertFalse(FolderMatcher.isScreenshot("DCIM/Camera/", "Screenshot_copied_to_camera.png"))

        assertTrue(
            FolderMatcher.isScreenshot(
                relativePath = "DCIM/Camera/",
                displayName = "PXL_20261205_120000.jpg",
                customFolders = setOf("DCIM/Camera")
            )
        )
    }

    @Test
    fun `matches user configured custom OEM folders`() {
        assertFalse(FolderMatcher.isScreenshot("Pictures/MyShots/", "cap_01.png"))
        assertTrue(
            FolderMatcher.isScreenshot(
                relativePath = "Pictures/MyShots/",
                displayName = "cap_01.png",
                customFolders = setOf("Pictures/MyShots")
            )
        )
    }
}
