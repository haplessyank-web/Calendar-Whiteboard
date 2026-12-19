package com.haplessyank.calendarwhiteboard

import android.graphics.Bitmap
import java.io.OutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/**
 * Writes one RGB PNG while accepting successive horizontal bitmap strips.
 * Only the current strip and a single scanline are held in memory.
 */
internal class StreamingPngWriter(
    private val output: OutputStream,
    private val maxBytes: Long = 100L * 1024L * 1024L
) {
    private var written = 0L
    private var finished = false
    private val idatBuffer = ByteArray(64 * 1024)
    private var idatUsed = 0

    private fun raw(bytes: ByteArray) {
        if (written + bytes.size > maxBytes) {
            throw IllegalStateException("PNG would exceed the 100 MB export limit. Reduce the timeline size or export fewer months.")
        }
        output.write(bytes)
        written += bytes.size
    }

    private fun intBytes(value: Int): ByteArray = byteArrayOf(
        (value ushr 24).toByte(), (value ushr 16).toByte(),
        (value ushr 8).toByte(), value.toByte()
    )

    private fun chunk(type: String, data: ByteArray, length: Int = data.size) {
        raw(intBytes(length))
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        raw(typeBytes)
        if (length > 0) raw(data.copyOfRange(0, length))
        val crc = CRC32()
        crc.update(typeBytes)
        if (length > 0) crc.update(data, 0, length)
        raw(intBytes(crc.value.toInt()))
    }

    private fun flushIdat() {
        if (idatUsed == 0) return
        chunk("IDAT", idatBuffer, idatUsed)
        idatUsed = 0
    }

    private val compressed = object : OutputStream() {
        override fun write(value: Int) {
            idatBuffer[idatUsed++] = value.toByte()
            if (idatUsed == idatBuffer.size) flushIdat()
        }
        override fun write(bytes: ByteArray, offset: Int, length: Int) {
            var at = offset
            var remaining = length
            while (remaining > 0) {
                val copy = minOf(remaining, idatBuffer.size - idatUsed)
                System.arraycopy(bytes, at, idatBuffer, idatUsed, copy)
                idatUsed += copy
                at += copy
                remaining -= copy
                if (idatUsed == idatBuffer.size) flushIdat()
            }
        }
        override fun flush() { flushIdat(); output.flush() }
    }

    private val deflater = Deflater(6)
    private val deflaterStream = DeflaterOutputStream(compressed, deflater, 64 * 1024)

    init {
        raw(byteArrayOf(137.toByte(), 80, 78, 71, 13, 10, 26, 10))
        val header = ByteBuffer.allocate(13)
            .putInt(1) // placeholder; replaced below
        header.clear()
        header.putInt(0) // width is supplied by begin()
        header.putInt(0) // height is supplied by begin()
        header.put(8)    // 8-bit channels
        header.put(2)    // truecolor RGB
        header.put(0).put(0).put(0)
        // IHDR is emitted by begin(width,height), not here.
    }

    private var begun = false
    fun begin(width: Int, height: Int) {
        check(!begun)
        require(width > 0 && height > 0)
        val header = ByteBuffer.allocate(13)
            .putInt(width).putInt(height).put(8).put(2).put(0).put(0).put(0).array()
        chunk("IHDR", header)
        begun = true
    }

    fun writeStrip(bitmap: Bitmap) {
        check(begun && !finished)
        require(bitmap.width > 0)
        val pixels = IntArray(bitmap.width)
        val scanline = ByteArray(bitmap.width * 3 + 1)
        for (y in 0 until bitmap.height) {
            bitmap.getPixels(pixels, 0, bitmap.width, 0, y, bitmap.width, 1)
            scanline[0] = 0 // PNG filter: None
            var p = 1
            for (color in pixels) {
                scanline[p++] = (color ushr 16).toByte()
                scanline[p++] = (color ushr 8).toByte()
                scanline[p++] = color.toByte()
            }
            deflaterStream.write(scanline)
        }
    }

    fun finish() {
        check(begun && !finished)
        deflaterStream.finish()
        flushIdat()
        chunk("IEND", ByteArray(0))
        output.flush()
        finished = true
        deflater.end()
    }
}
