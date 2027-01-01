package com.music.etherealv2

import com.music.etherealv2.download.isOutOfSpace
import com.music.etherealv2.download.storageFailureMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class DownloadStorageFailureTest {

    @Test
    fun `enospc is recognised at any depth of the cause chain`() {
        assertTrue(IOException("write failed: ENOSPC (No space left on device)").isOutOfSpace())
        assertTrue(IOException("wrapped", IllegalStateException("No space left on device")).isOutOfSpace())
        assertTrue(IOException("There is not enough space on the disk").isOutOfSpace())
    }

    @Test
    fun `network failures are not storage failures`() {
        assertFalse(IOException("Connection reset by peer").isOutOfSpace())
        assertFalse(IOException("timeout").isOutOfSpace())
        assertNull(storageFailureMessage(IOException("timeout")))
    }

    @Test
    fun `a storage fault is reported as one`() {
        assertEquals(
            "Not enough free storage to finish this download",
            storageFailureMessage(IOException("ENOSPC")),
        )
    }
}
