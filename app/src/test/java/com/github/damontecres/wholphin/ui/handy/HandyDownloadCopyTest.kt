package com.github.damontecres.wholphin.ui.handy

// ChiliFin: own tests for the phone download worker.

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

class HandyDownloadCopyTest {
    private open class ShortReads(
        bytes: ByteArray,
        private val chunk: Int,
    ) : ByteArrayInputStream(bytes) {
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, minOf(len, chunk))
    }

    @Test
    fun `a resumed megabyte of short reads is batched without losing the first sample or the tail`() {
        val bytes = ByteArray(1024 * 1024) { (it % 251).toByte() }
        val input = ShortReads(bytes, 8192)
        var writes = 0
        val output =
            object : ByteArrayOutputStream() {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    writes++
                    super.write(b, off, len)
                }
            }
        val samples = mutableListOf<Long>()
        val start = 5_000_000_000L
        val end =
            copyDownload(input, output, start, { 0L }, {}, {}) { loaded, _ ->
                assertEquals(start + output.size(), loaded)
                samples.add(loaded)
            }
        assertEquals(listOf(start + 8192), samples)
        assertEquals(5, writes) // 128 writes without batching
        assertEquals(start + bytes.size, end)
        assertArrayEquals(bytes, output.toByteArray())
    }

    @Test
    fun `progress skips missed intervals and keeps storage checks and checkpoints independent`() {
        val input = ShortReads(ByteArray(82), 1)
        val output = ByteArrayOutputStream()
        var now = 0L
        var checks = 0
        val samples = mutableListOf<Long>()
        val saves = mutableListOf<Long>()
        val end =
            copyDownload(input, output, 0, { now }, { now += 100 }, { checks++ }) { loaded, save ->
                assertEquals(output.size().toLong(), loaded)
                samples.add(now)
                if (save) saves.add(now)
                if (loaded == 1L) now += 2_400 // a slow foreground update
            }
        assertEquals(listOf(100L) + (2_600L..10_600L step 500), samples)
        assertEquals(listOf(10_100L), saves)
        assertEquals(10, checks)
        assertEquals(82L, end)
    }

    @Test
    fun `a failed read or cancellation leaves all received bytes available for resume`() {
        val bytes = ByteArray(31) { it.toByte() }
        for (error in listOf(IOException(), CancellationException())) {
            val input =
                object : ShortReads(bytes, 7) {
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        if (available() == 0) throw error
                        return super.read(b, off, len)
                    }
                }
            val output = ByteArrayOutputStream()
            val thrown =
                assertThrows(error.javaClass) {
                    copyDownload(input, output, 0, { 0L }, {}, {}) { _, _ -> }
                }
            assertEquals(error, thrown)
            assertArrayEquals(bytes, output.toByteArray())
        }
    }

    @Test
    fun `a partial write failure never appends the same data again on close`() {
        val output =
            object : ByteArrayOutputStream() {
                override fun write(b: ByteArray, off: Int, len: Int) {
                    super.write(b, off, 1)
                    throw IOException()
                }
            }
        assertThrows(IOException::class.java) {
            copyDownload(ByteArray(64).inputStream(), output, 0, { 0L }, {}, {}) { _, _ -> }
        }
        assertEquals(1, output.size())
    }
}
