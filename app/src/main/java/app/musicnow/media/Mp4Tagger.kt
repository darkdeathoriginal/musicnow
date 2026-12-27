package app.musicnow.media

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer

data class Tags(val title: String, val artist: String?, val coverJpeg: ByteArray? = null)

/**
 * Writes iTunes-style tags into an MP4/M4A file, which Android's muxer cannot do.
 *
 * The media data never moves: the tagged index (moov) goes to the end of the file and the old one
 * is turned into free space, so the sample offsets inside it stay valid.
 */
object Mp4Tagger {
    private class Box(val type: String, val offset: Long, val size: Long)

    fun tag(file: File, tags: Tags) = RandomAccessFile(file, "rw").use { raf ->
        val boxes = topLevelBoxes(raf)
        val moov = boxes.firstOrNull { it.type == "moov" } ?: throw IOException("no moov box")
        val old = ByteArray(moov.size.toInt())
        raf.seek(moov.offset)
        raf.readFully(old)
        val tagged = box("moov", children(old, 8).filter { typeOf(it) != "udta" }.concat() + metadata(tags))

        if (moov === boxes.last()) {
            raf.setLength(moov.offset)
        } else {
            raf.seek(moov.offset + 4)
            raf.write("free".toByteArray(Charsets.ISO_8859_1))
        }
        raf.seek(raf.length())
        raf.write(tagged)
    }

    private fun topLevelBoxes(raf: RandomAccessFile): List<Box> {
        val boxes = mutableListOf<Box>()
        val length = raf.length()
        val name = ByteArray(4)
        var offset = 0L
        while (offset + 8 <= length) {
            raf.seek(offset)
            var size = raf.readInt().toLong() and 0xffffffffL
            raf.readFully(name)
            if (size == 1L) size = raf.readLong() else if (size == 0L) size = length - offset
            if (size < 8 || offset + size > length) throw IOException("damaged MP4 file")
            boxes += Box(String(name, Charsets.ISO_8859_1), offset, size)
            offset += size
        }
        return boxes
    }

    private fun children(box: ByteArray, start: Int): List<ByteArray> {
        val result = mutableListOf<ByteArray>()
        var at = start
        while (at + 8 <= box.size) {
            val size = ByteBuffer.wrap(box, at, 4).int
            if (size < 8 || at + size > box.size) throw IOException("damaged MP4 index")
            result += box.copyOfRange(at, at + size)
            at += size
        }
        return result
    }

    private fun typeOf(box: ByteArray) = String(box, 4, 4, Charsets.ISO_8859_1)

    private fun metadata(tags: Tags): ByteArray {
        val items = buildList {
            add(item("\u00a9nam", TEXT, tags.title.toByteArray()))
            tags.artist?.let { add(item("\u00a9ART", TEXT, it.toByteArray())) }
            tags.coverJpeg?.let { add(item("covr", JPEG, it)) }
        }
        val handler = box("hdlr", ByteArray(8) + "mdirappl".toByteArray() + ByteArray(9))
        return box("udta", box("meta", ByteArray(4) + handler + box("ilst", items.concat())))
    }

    private fun item(name: String, type: Int, value: ByteArray) =
        box(name, box("data", ByteBuffer.allocate(8).putInt(type).putInt(0).array() + value))

    private fun box(type: String, content: ByteArray): ByteArray =
        ByteBuffer.allocate(8 + content.size)
            .putInt(8 + content.size)
            .put(type.toByteArray(Charsets.ISO_8859_1))
            .put(content)
            .array()

    private fun List<ByteArray>.concat(): ByteArray =
        ByteArrayOutputStream(sumOf { it.size }).also { out -> forEach(out::write) }.toByteArray()

    private const val TEXT = 1
    private const val JPEG = 13
}
