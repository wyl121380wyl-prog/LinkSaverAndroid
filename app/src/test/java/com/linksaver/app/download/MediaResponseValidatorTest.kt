package com.linksaver.app.download

import com.linksaver.app.domain.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class MediaResponseValidatorTest {
    @Test
    fun rejectsAudioReturnedForVideoCandidate() {
        assertThrows(IOException::class.java) {
            MediaResponseValidator.validate(MediaKind.VIDEO, "audio/mpeg", "ID3".toByteArray())
        }
    }

    @Test
    fun rejectsHtmlErrorPageReturnedWithSuccessStatus() {
        assertThrows(IOException::class.java) {
            MediaResponseValidator.validate(
                MediaKind.IMAGE,
                "text/html",
                "<!doctype html><html>".toByteArray()
            )
        }
    }

    @Test
    fun acceptsJpegImage() {
        MediaResponseValidator.validate(
            MediaKind.IMAGE,
            "image/jpeg",
            byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x00)
        )
    }

    @Test
    fun accepts206OnlyWhenContentRangeCoversTheWholeObject() {
        assertEquals(100L, MediaResponseValidator.completeContentRangeLength("bytes 0-99/100", 100L))
        assertEquals(null, MediaResponseValidator.completeContentRangeLength("bytes 0-99/500", 100L))
        assertEquals(null, MediaResponseValidator.completeContentRangeLength("bytes 100-199/500", 100L))
        assertEquals(null, MediaResponseValidator.completeContentRangeLength("bytes 0-99/100", 90L))
    }

    @Test
    fun sniffsWebpAndHeicMimeFromImageBytes() {
        val webp = "RIFF0000WEBP".toByteArray(Charsets.US_ASCII)
        val heic = byteArrayOf(
            0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'h'.code.toByte(), 'e'.code.toByte(), 'i'.code.toByte(), 'c'.code.toByte()
        )
        assertEquals("image/webp", MediaResponseValidator.sniffMime(webp))
        assertEquals("image/heic", MediaResponseValidator.sniffMime(heic))
        MediaResponseValidator.validate(MediaKind.IMAGE, "application/octet-stream", heic)
    }

    @Test
    fun acceptsMp4EvenWhenCdnUsesGenericBinaryMime() {
        val prefix = byteArrayOf(
            0x00, 0x00, 0x00, 0x18, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte()
        )
        MediaResponseValidator.validate(MediaKind.VIDEO, "application/octet-stream", prefix)
    }
}
