package app.musicnow.media

import android.annotation.SuppressLint
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

/** Copies encoded tracks into a normal file without re-encoding, like `ffmpeg -c copy`. */
object TrackMuxer {
    enum class Container(val format: Int) {
        MP4(MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4),
        WEBM(MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM),
        OGG(MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG),
    }

    private class Source(val extractor: MediaExtractor, val track: Int)

    @SuppressLint("WrongConstant") // extractor and codec flags share the key-frame bit, the only one kept
    suspend fun mux(inputs: List<File>, output: File, container: Container) {
        val muxer = MediaMuxer(output.path, container.format)
        val extractors = mutableListOf<MediaExtractor>()
        val sources = mutableListOf<Source>()
        try {
            var bufferSize = 1 shl 20
            for (file in inputs) {
                val extractor = MediaExtractor()
                extractors += extractor
                extractor.setDataSource(file.path)
                if (extractor.trackCount == 0) throw IOException("the downloaded file has no tracks")
                extractor.selectTrack(0)
                val format = extractor.getTrackFormat(0)
                sources += Source(extractor, muxer.addTrack(format))
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    bufferSize = maxOf(bufferSize, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
                }
            }
            muxer.start()
            var buffer = ByteBuffer.allocateDirect(bufferSize)
            val info = MediaCodec.BufferInfo()
            while (true) {
                currentCoroutineContext().ensureActive()
                // the earliest sample first keeps audio and video interleaved
                val source = sources.filter { it.extractor.sampleTime >= 0 }.minByOrNull { it.extractor.sampleTime } ?: break
                val extractor = source.extractor
                if (extractor.sampleSize > buffer.capacity()) buffer = ByteBuffer.allocateDirect(extractor.sampleSize.toInt())
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.set(0, size, extractor.sampleTime, extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC)
                muxer.writeSampleData(source.track, buffer, info)
                extractor.advance()
            }
            muxer.stop()
        } catch (e: IllegalStateException) {
            throw IOException("could not write ${output.name}", e)
        } finally {
            extractors.forEach { it.release() }
            muxer.release()
        }
    }
}
