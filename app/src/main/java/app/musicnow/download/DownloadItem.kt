package app.musicnow.download

import app.musicnow.engine.Choice
import app.musicnow.engine.EngineError
import app.musicnow.engine.Kind
import app.musicnow.engine.text
import org.json.JSONObject

sealed interface DownloadState {
    data object Queued : DownloadState
    data class Running(val received: Long, val total: Long) : DownloadState {
        /** Null until the size is known. */
        val fraction: Float? get() = if (total > 0) (received.toFloat() / total).coerceIn(0f, 1f) else null
    }
    data object Saving : DownloadState
    data class Done(val uri: String, val mime: String, val size: Long) : DownloadState
    data class Failed(val error: EngineError) : DownloadState

    val isActive: Boolean get() = this is Queued || this is Running || this is Saving
}

data class DownloadItem(
    val id: String,
    val videoId: String,
    val title: String,
    val channel: String?,
    val choice: Choice,
    val state: DownloadState,
) {
    val thumbnail: String get() = "https://i.ytimg.com/vi/$videoId/mqdefault.jpg"

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("videoId", videoId)
        .put("title", title)
        .put("channel", channel)
        .put("kind", choice.kind.id)
        .put("quality", choice.quality)
        .apply {
            when (state) {
                is DownloadState.Done -> put("uri", state.uri).put("mime", state.mime).put("size", state.size)
                is DownloadState.Failed -> put("error", state.error.name)
                else -> Unit
            }
        }

    companion object {
        /** Anything that was still running when the app died comes back as interrupted. */
        fun fromJson(json: JSONObject) = DownloadItem(
            id = json.getString("id"),
            videoId = json.getString("videoId"),
            title = json.getString("title"),
            channel = json.text("channel"),
            choice = Choice(Kind.of(json.getString("kind")), json.text("quality")),
            state = json.text("uri")
                ?.let { DownloadState.Done(it, json.getString("mime"), json.getLong("size")) }
                ?: DownloadState.Failed(json.text("error")?.let(EngineError::of) ?: EngineError.INTERRUPTED),
        )
    }
}
