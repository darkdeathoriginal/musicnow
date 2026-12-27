package app.musicnow

import app.musicnow.media.Mp4Tagger
import app.musicnow.media.OggTagger
import app.musicnow.media.Tags
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class TaggerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun box(type: String, content: ByteArray = ByteArray(0)) =
        ByteBuffer.allocate(8 + content.size).putInt(8 + content.size).put(type.toByteArray()).put(content).array()

    private fun types(file: ByteArray): List<String> = buildList {
        var at = 0
        while (at < file.size) {
            add(String(file, at + 4, 4, Charsets.ISO_8859_1))
            at += ByteBuffer.wrap(file, at, 4).int
        }
        assertEquals(file.size, at)
    }

    @Test
    fun `an index before the media is freed so the media stays where it was`() {
        val front = box("ftyp") + box("moov", box("mvhd") + box("udta", ByteArray(5)))
        val media = box("mdat", ByteArray(50) { it.toByte() })
        val file = folder.newFile().apply { writeBytes(front + media) }
        Mp4Tagger.tag(file, Tags("Título", "Artist", byteArrayOf(1, 2, 3)))

        val result = file.readBytes()
        assertEquals(listOf("ftyp", "free", "mdat", "moov"), types(result))
        assertArrayEquals(media, result.copyOfRange(front.size, front.size + media.size))
        assertTrue(result.decodeToString().contains("Título"))
    }

    @Test
    fun `an index at the end is replaced`() {
        val file = folder.newFile().apply { writeBytes(box("ftyp") + box("mdat", ByteArray(9)) + box("moov", box("mvhd"))) }
        Mp4Tagger.tag(file, Tags("Title", null))
        assertEquals(listOf("ftyp", "mdat", "moov"), types(file.readBytes()))
    }

    private fun page(sequence: Int, body: ByteArray): ByteArray {
        val lacing = ByteArray(body.size / 255 + 1) { 255.toByte() }.also { it[it.lastIndex] = (body.size % 255).toByte() }
        return ByteBuffer.allocate(27 + lacing.size + body.size).order(ByteOrder.LITTLE_ENDIAN)
            .put("OggS".toByteArray()).put(0).put(0).putLong(0).putInt(7).putInt(sequence).putInt(0)
            .put(lacing.size.toByte()).put(lacing).put(body).array()
    }

    @Test
    fun `only the comment page of an Ogg file changes`() {
        val head = page(0, "OpusHead".toByteArray() + ByteArray(11))
        val audio = page(2, ByteArray(700) { it.toByte() })
        val input = folder.newFile().apply { writeBytes(head + page(1, "OpusTags".toByteArray() + ByteArray(8)) + audio) }
        val output = folder.newFile()
        // long enough to need more than one lacing value
        OggTagger.tag(input, output, Tags("T".repeat(300), "Artist"))

        val result = output.readBytes()
        assertArrayEquals(head, result.copyOf(head.size))
        assertArrayEquals(audio, result.copyOfRange(result.size - audio.size, result.size))
        val body = ByteArrayOutputStream().apply { write(result, head.size, result.size - head.size - audio.size) }
        assertTrue(body.toString().contains("ARTIST=Artist"))
        assertEquals(1, ByteBuffer.wrap(result, head.size + 18, 4).order(ByteOrder.LITTLE_ENDIAN).int)
    }
}
