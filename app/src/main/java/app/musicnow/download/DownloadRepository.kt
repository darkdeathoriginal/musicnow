package app.musicnow.download

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import android.util.Log
import app.musicnow.engine.Choice
import app.musicnow.engine.EngineError
import app.musicnow.engine.EngineException
import app.musicnow.engine.Kind
import app.musicnow.engine.Tracks
import app.musicnow.engine.YoutubeEngine
import app.musicnow.media.CoverArt
import app.musicnow.media.MediaLibrary
import app.musicnow.media.Mp4Tagger
import app.musicnow.media.OggTagger
import app.musicnow.media.Tags
import app.musicnow.media.TrackMuxer
import app.musicnow.media.TrackMuxer.Container
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** The download queue and history. Lives as long as the app process. */
class DownloadRepository(
    private val context: Context,
    private val engine: YoutubeEngine,
    private val scope: CoroutineScope,
) {
    private val library = MediaLibrary(context)
    private val covers = CoverArt()
    private val history = AtomicFile(File(context.filesDir, "downloads.json"))
    private val slots = Semaphore(MAX_PARALLEL)
    private val jobs = ConcurrentHashMap<String, Job>()

    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            // progress is not worth writing to disk, a change of state is
            _items.map { list -> list.map { if (it.state.isActive) it.copy(state = DownloadState.Queued) else it } }
                .distinctUntilChanged()
                .drop(1)
                .collect(::save)
        }
    }

    fun enqueue(videoId: String, title: String, channel: String?, choice: Choice) {
        val item = DownloadItem(newId(), videoId, title, channel, choice, DownloadState.Queued)
        _items.update { listOf(item) + it }
        start(item)
    }

    fun retry(id: String) {
        val item = find(id)?.takeIf { it.state is DownloadState.Failed } ?: return
        // a new id keeps leftovers of the failed run away from this one
        val fresh = item.copy(id = newId(), state = DownloadState.Queued)
        _items.update { list -> list.map { if (it.id == id) fresh else it } }
        start(fresh)
    }

    fun cancel(id: String) {
        remove(id)
        jobs[id]?.cancel()
    }

    /** Takes the entry off the list and keeps the file. */
    fun remove(id: String) = _items.update { list -> list.filterNot { it.id == id } }

    fun deleteFile(id: String) {
        val done = find(id)?.state as? DownloadState.Done
        remove(id)
        if (done != null) scope.launch(Dispatchers.IO) { library.delete(Uri.parse(done.uri)) }
    }

    fun cancelAll() = _items.value.filter { it.state.isActive }.forEach { cancel(it.id) }

    private fun find(id: String) = _items.value.find { it.id == id }

    private fun newId() = UUID.randomUUID().toString().take(13)

    private fun setState(id: String, state: DownloadState) =
        _items.update { list -> list.map { if (it.id == id) it.copy(state = state) else it } }

    private fun start(item: DownloadItem) {
        DownloadService.start(context)
        val job = scope.launch {
            try {
                slots.withPermit { run(item) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "download failed", e)
                setState(item.id, DownloadState.Failed(errorOf(e)))
            } finally {
                jobs.remove(item.id)
                engine.workDir.listFiles { file -> file.name.startsWith(item.id) }?.forEach { it.delete() }
            }
        }
        jobs[item.id] = job
        if (job.isCompleted) jobs.remove(item.id)
    }

    private suspend fun run(item: DownloadItem) {
        setState(item.id, DownloadState.Running(0, 0))
        val tracks = engine.download(item.id, item.videoId, item.choice) { received, total ->
            setState(item.id, DownloadState.Running(received, total))
        }
        setState(item.id, DownloadState.Saving)
        val done = withContext(Dispatchers.IO) { finish(item, tracks) }
        setState(item.id, done)
    }

    private suspend fun finish(item: DownloadItem, tracks: Tracks): DownloadState.Done {
        val tags = Tags(tracks.title, tracks.author)
        val base = File(engine.workDir, "${item.id}_out")
        val webm = tracks.video?.extension == "webm"
        val (file, extension, mime) = when {
            webm -> {
                TrackMuxer.mux(listOf(tracks.video, tracks.audio), base, Container.WEBM)
                Triple(base, "webm", "video/webm")
            }
            tracks.video != null -> {
                TrackMuxer.mux(listOf(tracks.video, tracks.audio), base, Container.MP4)
                tagOrKeep { Mp4Tagger.tag(base, tags) }
                Triple(base, "mp4", "video/mp4")
            }
            tracks.audio.extension == "webm" -> {
                TrackMuxer.mux(listOf(tracks.audio), base, Container.OGG)
                val tagged = File(engine.workDir, "${item.id}_tagged")
                val ok = tagOrKeep { OggTagger.tag(base, tagged, tags) }
                Triple(if (ok) tagged else base, "ogg", "audio/ogg")
            }
            else -> {
                TrackMuxer.mux(listOf(tracks.audio), base, Container.MP4)
                tagOrKeep { Mp4Tagger.tag(base, tags.copy(coverJpeg = covers.load(item.videoId))) }
                Triple(base, "m4a", "audio/mp4")
            }
        }
        tracks.audio.delete()
        tracks.video?.delete()
        val name = if (tracks.quality != null) "${tracks.title} (${tracks.quality})" else tracks.title
        return DownloadState.Done(library.save(file, name, extension, mime).toString(), mime, file.length())
    }

    /** A file without tags is still worth having. */
    private fun tagOrKeep(tag: () -> Unit): Boolean = try {
        tag()
        true
    } catch (e: Exception) {
        Log.w(TAG, "tagging failed", e)
        false
    }

    private fun errorOf(e: Exception) = when {
        e is EngineException && e.error != EngineError.FAILED -> e.error
        e.message.orEmpty().contains("ENOSPC") || engine.workDir.usableSpace < LOW_SPACE_BYTES -> EngineError.STORAGE
        e.message.orEmpty().contains("network:") -> EngineError.NETWORK
        else -> EngineError.FAILED
    }

    private fun load(): List<DownloadItem> = try {
        val array = JSONArray(history.readFully().decodeToString())
        List(array.length()) { DownloadItem.fromJson(array.getJSONObject(it)) }
    } catch (_: java.io.FileNotFoundException) {
        emptyList()
    } catch (e: Exception) {
        Log.w(TAG, "download history is unreadable", e)
        emptyList()
    }

    private fun save(items: List<DownloadItem>) {
        val stream = try {
            history.startWrite()
        } catch (e: IOException) {
            Log.w(TAG, "could not save the download history", e)
            return
        }
        try {
            stream.write(JSONArray(items.map { it.toJson() }).toString().toByteArray())
            history.finishWrite(stream)
        } catch (e: IOException) {
            Log.w(TAG, "could not save the download history", e)
            history.failWrite(stream)
        }
    }

    private companion object {
        const val TAG = "Downloads"
        const val MAX_PARALLEL = 2
        const val LOW_SPACE_BYTES = 20L * 1024 * 1024
    }
}
