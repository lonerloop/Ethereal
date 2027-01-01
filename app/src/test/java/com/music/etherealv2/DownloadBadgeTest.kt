package com.music.etherealv2

import com.music.etherealv2.download.offlinePackageBadge
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadBadgeTest {

    @Test
    fun `offline manifest packages report the stored container`() {
        assertEquals("HLS", offlinePackageBadge(dash = false))

        assertEquals("HLS", offlinePackageBadge(dash = true))
    }
}
