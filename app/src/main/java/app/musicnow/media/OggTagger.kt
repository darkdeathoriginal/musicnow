package app.musicnow.media

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Replaces the comment page of an Ogg Opus file with one that carries title and artist. */
object OggTagger {
    private const val MAX_PAGE_BODY = 255 * 255 - 1

    fun tag(input: File, output: File, tags: Tags) {
        DataInputStream(input.inputStream().buffered()).use { source ->
            output.outputStream().buffered().use { sink ->
                val head = readPage(source)
                val comments = readPage(source)
                if (!head.startsWith("OpusHead") || !comments.startsWith("OpusTags")) throw IOException("not an Ogg Opus file")
                sink.write(head.bytes)
                sink.write(comments.withBody(opusTags(tags)))
                source.copyTo(sink)
            }
        }
    }

    private class Page(val bytes: ByteArray, val headerSize: Int) {
        fun startsWith(text: String) =
            bytes.size >= headerSize + text.length && String(bytes, headerSize, text.length, Charsets.ISO_8859_1) == text

        /** Same stream, position and sequence number, new content. */
        fun withBody(body: ByteArray): ByteArray {
            require(body.size <= MAX_PAGE_BODY) { "tags are too long" }
            val lacing = ByteArray(body.size / 255 + 1) { 255.toByte() }
            lacing[lacing.lastIndex] = (body.size % 255).toByte()
            val page = bytes.copyOf(26) + lacing.size.toByte() + lacing + body
            page.fill(0, 22, 26)
            ByteBuffer.wrap(page).order(ByteOrder.LITTLE_ENDIAN).putInt(22, crc(page))
            return page
        }
    }

    private fun readPage(source: DataInputStream): Page {
        val header = ByteArray(27)
        try {
            source.readFully(header)
        } catch (_: EOFException) {
            throw IOException("Ogg file is too short")
        }
        if (String(header, 0, 4, Charsets.ISO_8859_1) != "OggS") throw IOException("not an Ogg file")
        val lacing = ByteArray(header[26].toInt() and 0xff).also(source::readFully)
        val body = ByteArray(lacing.sumOf { it.toInt() and 0xff }).also(source::readFully)
        return Page(header + lacing + body, header.size + lacing.size)
    }

    private fun opusTags(tags: Tags): ByteArray {
        val out = ByteArrayOutputStream()
        fun int(value: Int) = out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array())
        fun text(value: String) = value.toByteArray().let {
            int(it.size)
            out.write(it)
        }
        val comments = listOfNotNull("TITLE=${tags.title}", tags.artist?.let { "ARTIST=$it" })
        out.write("OpusTags".toByteArray())
        text("MusicNow")
        int(comments.size)
        comments.forEach(::text)
        return out.toByteArray()
    }

    private val CRC_TABLE = IntArray(256) { index ->
        var value = index shl 24
        repeat(8) { value = if (value < 0) (value shl 1) xor 0x04c11db7 else value shl 1 }
        value
    }

    internal fun crc(data: ByteArray): Int =
        data.fold(0) { crc, byte -> (crc shl 8) xor CRC_TABLE[(crc ushr 24) xor (byte.toInt() and 0xff)] }
}
