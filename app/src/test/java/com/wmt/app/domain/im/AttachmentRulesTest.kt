package com.wmt.app.domain.im

import com.wmt.app.domain.im.ImFixtures.attachment
import com.wmt.app.domain.im.ImFixtures.limits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class AttachmentRulesTest {

    private val limits = limits() // jpg, png, pdf; 10 MB; 5 per message
    private val mb = 1024L * 1024L

    @Test
    fun `an allowed type within the limit passes`() {
        assertNull(fileProblem("report.pdf", 2 * mb, limits))
    }

    @Test
    fun `a refused type is named`() {
        assertEquals("diagram.svg: that file type cannot be sent.", fileProblem("diagram.svg", 1_000, limits))
        assertEquals("README: that file type cannot be sent.", fileProblem("README", 1_000, limits))
    }

    @Test
    fun `the extension is compared lower-cased`() {
        assertNull(fileProblem("PHOTO.JPG", 1_000, limits))
    }

    @Test
    fun `a file over the limit is refused`() {
        assertNull(fileProblem("big.pdf", 10 * mb, limits))
        assertEquals("big.pdf is larger than 10 MB.", fileProblem("big.pdf", 10 * mb + 1, limits))
    }

    @Test
    fun `an unknown size is left to the server`() {
        assertNull(fileProblem("photo.png", null, limits))
    }

    @Test
    fun `too many files is refused`() {
        val one = PendingFile("content://1", "a.pdf", 10)
        assertNull(filesProblem(already = 4, adding = listOf(one), limits = limits))
        assertEquals(
            "You can send at most 5 files in one message.",
            filesProblem(already = 5, adding = listOf(one), limits = limits),
        )
    }

    @Test
    fun `expiry is checked by the flag, the missing url, and the date`() {
        val now = Instant.parse("2026-12-07T00:00:00Z")
        assertFalse(attachment(expiresAt = now.plusSeconds(60)).isExpired(now))
        assertTrue(attachment(expired = true).isExpired(now))
        // Loaded before the purge: still says expired false, but the date has passed.
        assertTrue(attachment(expired = false, expiresAt = now.minusSeconds(1)).isExpired(now))
        assertTrue(attachment(expiresAt = now).isExpired(now))
    }

    @Test
    fun `sizes read in KB and MB`() {
        assertEquals("47 KB", fileSizeLabel(48_213))
        assertEquals("1.5 MB", fileSizeLabel(1_572_864))
        assertEquals("512 B", fileSizeLabel(512))
    }
}
