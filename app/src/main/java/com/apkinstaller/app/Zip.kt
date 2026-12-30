package com.apkinstaller.app

import java.io.Closeable
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.util.zip.CRC32
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream

/**
 * Reads a zip through an open file channel. The system ZipFile needs a path, but files picked in
 * another app arrive as an open file only; this way a large XAPK is never copied just to be read.
 */
class Zip(private val ch: FileChannel) : Closeable {

    class Entry(val name: String, val method: Int, val crc: Long, val packed: Long, val size: Long, val offset: Long) {
        val fileName get() = name.substringAfterLast('/')
        val isDir get() = name.endsWith("/")
    }

    val entries: List<Entry> = readDirectory()

    operator fun get(name: String): Entry? = entries.firstOrNull { it.name == name }

    private fun bytes(at: Long, n: Int): ByteBuffer {
        if (at < 0 || n < 0 || at + n > ch.size()) throw IOException("The file is damaged or incomplete")
        val b = ByteBuffer.allocate(n).order(ByteOrder.LITTLE_ENDIAN)
        while (b.hasRemaining()) if (ch.read(b, at + b.position()) < 0) throw EOFException()
        b.flip()
        return b
    }

    private fun readDirectory(): List<Entry> {
        val size = ch.size()
        if (size < 22) throw IOException("Not a zip file")
        val tail = minOf(size, 22L + 0xFFFF).toInt()
        val b = bytes(size - tail, tail)
        var p = tail - 22
        while (p >= 0 && b.getInt(p) != END) p--
        if (p < 0) throw IOException("Not a zip file")
        var count = (b.getShort(p + 10).toInt() and 0xFFFF).toLong()
        var dirSize = b.getInt(p + 12).u()
        var dirAt = b.getInt(p + 16).u()
        val endAt = size - tail + p
        if ((count == 0xFFFFL || dirSize == MAX32 || dirAt == MAX32) && endAt >= 20) {
            val loc = bytes(endAt - 20, 20)
            if (loc.getInt(0) == END64_LOCATOR) {
                val e = bytes(loc.getLong(8), 56)
                count = e.getLong(32); dirSize = e.getLong(40); dirAt = e.getLong(48)
            }
        }
        if (dirSize > 64L shl 20) throw IOException("The file is damaged or incomplete")
        val d = bytes(dirAt, dirSize.toInt())
        val out = ArrayList<Entry>()
        var i = 0L
        while (i++ < count) {
            if (d.remaining() < 46 || d.getInt(d.position()) != CENTRAL) throw IOException("The file is damaged or incomplete")
            val s = d.position()
            val nameLen = d.getShort(s + 28).toInt() and 0xFFFF
            val extraLen = d.getShort(s + 30).toInt() and 0xFFFF
            val noteLen = d.getShort(s + 32).toInt() and 0xFFFF
            if (d.remaining() < 46 + nameLen + extraLen + noteLen) throw IOException("The file is damaged or incomplete")
            var packed = d.getInt(s + 20).u()
            var full = d.getInt(s + 24).u()
            var offset = d.getInt(s + 42).u()
            // Zip64: the real numbers are in an extra field, only those that did not fit
            var x = s + 46 + nameLen
            val xEnd = x + extraLen
            while (x + 4 <= xEnd) {
                val id = d.getShort(x).toInt() and 0xFFFF
                val len = d.getShort(x + 2).toInt() and 0xFFFF
                if (id == 1) {
                    var q = x + 4
                    val qEnd = minOf(q + len, xEnd)
                    if (full == MAX32 && q + 8 <= qEnd) { full = d.getLong(q); q += 8 }
                    if (packed == MAX32 && q + 8 <= qEnd) { packed = d.getLong(q); q += 8 }
                    if (offset == MAX32 && q + 8 <= qEnd) offset = d.getLong(q)
                }
                x += 4 + len
            }
            out += Entry(String(d.array(), s + 46, nameLen, Charsets.UTF_8), d.getShort(s + 10).toInt(),
                d.getInt(s + 16).u(), packed, full, offset)
            d.position(s + 46 + nameLen + extraLen + noteLen)
        }
        return out
    }

    fun open(e: Entry): InputStream {
        val h = bytes(e.offset, 30)
        if (h.getInt(0) != LOCAL) throw IOException("The file is damaged or incomplete")
        val start = e.offset + 30 + (h.getShort(26).toInt() and 0xFFFF) + (h.getShort(28).toInt() and 0xFFFF)
        val raw = Range(start, start + e.packed)
        return when (e.method) {
            0 -> raw
            8 -> object : InflaterInputStream(raw, Inflater(true), 1 shl 16) {
                override fun close() { super.close(); inf.end() }
            }
            else -> throw IOException("This file uses a compression that is not supported")
        }
    }

    /** The zip file itself, from the first byte to the last. */
    fun whole(): InputStream = Range(0, ch.size())

    /** Copies one entry and checks its size and checksum. */
    fun copy(e: Entry, out: OutputStream, progress: (Long) -> Unit = {}) {
        val crc = CRC32()
        var done = 0L
        val buf = ByteArray(1 shl 17)
        open(e).use { s ->
            while (true) {
                val n = s.read(buf)
                if (n < 0) break
                done += n
                if (done > e.size) throw IOException("The file is damaged or incomplete")
                crc.update(buf, 0, n)
                out.write(buf, 0, n)
                progress(n.toLong())
            }
        }
        if (done != e.size || crc.value != e.crc) throw IOException("The file is damaged or incomplete")
    }

    /** A small text entry; [max] keeps a broken file from filling the memory. */
    fun text(e: Entry, max: Int = 4 shl 20): String {
        if (e.size > max) throw IOException("The file is damaged or incomplete")
        val o = java.io.ByteArrayOutputStream()
        copy(e, o)
        return String(o.toByteArray(), Charsets.UTF_8)
    }

    private inner class Range(private var at: Long, private val end: Long) : InputStream() {
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (at >= end) return -1
            val n = ch.read(ByteBuffer.wrap(b, off, minOf(len.toLong(), end - at).toInt()), at)
            if (n < 0) throw EOFException("The file is damaged or incomplete")
            at += n
            return n
        }
    }

    override fun close() = ch.close()

    private companion object {
        const val END = 0x06054b50
        const val END64_LOCATOR = 0x07064b50
        const val CENTRAL = 0x02014b50
        const val LOCAL = 0x04034b50
        const val MAX32 = 0xFFFFFFFFL
        fun Int.u() = toLong() and MAX32
    }
}
