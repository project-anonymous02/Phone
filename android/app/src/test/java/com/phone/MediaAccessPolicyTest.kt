package com.phone

import android.Manifest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaAccessPolicyTest {
    @Test fun api32RequiresLegacyStoragePermission() {
        val granted = setOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        assertTrue(MediaAccessPolicy.canRead(MediaKind.Images, 32) { it in granted })
        assertFalse(MediaAccessPolicy.canRead(MediaKind.Audio, 32) { false })
    }

    @Test fun api33UsesPerMediaPermissions() {
        val granted = setOf(Manifest.permission.READ_MEDIA_IMAGES)
        assertTrue(MediaAccessPolicy.canRead(MediaKind.Images, 33) { it in granted })
        assertFalse(MediaAccessPolicy.canRead(MediaKind.Videos, 33) { it in granted })
        assertFalse(MediaAccessPolicy.canRead(MediaKind.Audio, 33) { it in granted })
    }

    @Test fun api34SelectedVisualAccessDoesNotGrantAudio() {
        val granted = setOf(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        assertTrue(MediaAccessPolicy.canRead(MediaKind.Images, 34) { it in granted })
        assertTrue(MediaAccessPolicy.canRead(MediaKind.Videos, 34) { it in granted })
        assertFalse(MediaAccessPolicy.canRead(MediaKind.Audio, 34) { it in granted })
    }
}
