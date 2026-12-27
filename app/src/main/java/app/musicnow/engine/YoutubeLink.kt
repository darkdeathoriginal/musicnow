package app.musicnow.engine

import java.net.URI

/** Finds a YouTube video id in typed, pasted or shared text. */
object YoutubeLink {
    private val HOSTS = setOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be", "www.youtu.be")
    private val LINK = Regex("""\bhttps?://\S+""", RegexOption.IGNORE_CASE)
    private val BARE_LINK = Regex("""^(?:[\w-]+\.)?(?:youtube\.com|youtu\.be)/\S+$""", RegexOption.IGNORE_CASE)
    private val ID = Regex("""[\w-]{11}""")
    private val PATHS = setOf("shorts", "live", "embed", "v")

    fun videoId(text: String): String? {
        val trimmed = text.trim()
        val raw = LINK.find(trimmed)?.value
            ?: BARE_LINK.find(trimmed)?.let { "https://${it.value}" }
            ?: return null
        val uri = runCatching { URI(raw.trimEnd(')', ']', '.', ',', '!', '?', '>')) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (host !in HOSTS) return null
        val segments = uri.path.orEmpty().split('/').filter { it.isNotEmpty() }
        val id = when {
            host.endsWith("youtu.be") -> segments.firstOrNull()
            segments.firstOrNull() == "watch" ->
                uri.rawQuery.orEmpty().split('&').firstOrNull { it.startsWith("v=") }?.removePrefix("v=")
            segments.firstOrNull() in PATHS -> segments.getOrNull(1)
            else -> null
        }
        return id?.takeIf { ID.matches(it) }
    }
}
