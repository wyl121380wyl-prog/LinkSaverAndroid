package com.linksaver.app.download

import com.linksaver.app.domain.MediaKind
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
    fun acceptsMp4EvenWhenCdnUsesGenericBinaryMime() {
        val prefix = byteArrayOf(
            0x00, 0x00, 0x00, 0x18, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte()
        )
        MediaResponseValidator.validate(MediaKind.VIDEO, "application/octet-stream", prefix)
    }
}
