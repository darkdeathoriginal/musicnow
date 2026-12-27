package app.musicnow.engine

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException

data class Video(
    val id: String,
    val title: String,
    val channel: String?,
    val duration: String?,
    val views: Long,
    val published: String?,
) {
    val thumbnail: String get() = "https://i.ytimg.com/vi/$id/mqdefault.jpg"

    companion object {
        fun fromJson(json: JSONObject) = Video(
            id = json.getString("id"),
            title = json.getString("title"),
            channel = json.text("channel"),
            duration = json.text("duration"),
            views = json.optLong("views"),
            published = json.text("published"),
        )
    }
}

enum class Kind(val id: String) {
    M4A("m4a"), OPUS("opus"), VIDEO("video");

    companion object {
        fun of(id: String) = entries.first { it.id == id }
    }
}

/** What to download: an audio kind, or video at a quality such as "720p". */
data class Choice(val kind: Kind, val quality: String? = null)

data class DownloadOption(val choice: Choice, val container: String, val size: Long)

data class VideoInfo(
    val id: String,
    val title: String,
    val author: String?,
    val durationSeconds: Long,
    val isLive: Boolean,
    val audio: List<DownloadOption>,
    val video: List<DownloadOption>,
) {
    companion object {
        fun fromJson(json: JSONObject): VideoInfo {
            val options = json.getJSONObject("options")
            return VideoInfo(
                id = json.getString("id"),
                title = json.getString("title"),
                author = json.text("author"),
                durationSeconds = json.optLong("duration"),
                isLive = json.optBoolean("isLive"),
                audio = options.getJSONArray("audio").toOptions(),
                video = options.getJSONArray("video").toOptions(),
            )
        }

        private fun JSONArray.toOptions() = List(length()) {
            val option = getJSONObject(it)
            DownloadOption(
                choice = Choice(Kind.of(option.getString("kind")), option.text("quality")),
                container = option.getString("container"),
                size = option.optLong("size"),
            )
        }
    }
}

/** Raw track files as YouTube serves them, before they are joined and tagged. */
data class Tracks(val audio: File, val video: File?, val title: String, val author: String?, val quality: String?) {
    companion object {
        fun fromJson(json: JSONObject, dir: File) = Tracks(
            audio = File(dir, json.getString("audioFile")),
            video = json.text("videoFile")?.let { File(dir, it) },
            title = json.getString("title"),
            author = json.text("author"),
            quality = json.text("quality"),
        )
    }
}

data class SignInCode(val url: String, val code: String)

enum class EngineError {
    LOGIN_REQUIRED, SIGNIN_CHECK, IP_BLOCKED, AGE_RESTRICTED, UNAVAILABLE, LIVE, LOGIN_EXPIRED,
    NETWORK, WEBVIEW, INTERRUPTED, STORAGE, FAILED;

    companion object {
        fun of(code: String) = entries.find { it.name == code } ?: FAILED
    }
}

class EngineException(val error: EngineError, message: String) : IOException(message)

/** org.json turns a JSON null into the string "null"; this keeps it null. */
fun JSONObject.text(name: String): String? = if (isNull(name)) null else getString(name)
