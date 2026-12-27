package app.musicnow.update

import org.json.JSONObject

/** A published GitHub release that carries an APK. */
data class Release(val version: String, val notes: String, val apkUrl: String, val size: Long, val sha256: String?) {
    companion object {
        /** Null when the release has no APK attached. */
        fun fromJson(json: JSONObject): Release? {
            val assets = json.getJSONArray("assets")
            val apk = (0 until assets.length()).map(assets::getJSONObject)
                .firstOrNull { it.getString("name").endsWith(".apk") } ?: return null
            return Release(
                version = json.getString("tag_name").removePrefix("v"),
                notes = if (json.isNull("body")) "" else json.getString("body").trim(),
                apkUrl = apk.getString("browser_download_url"),
                size = apk.getLong("size"),
                sha256 = apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"),
            )
        }
    }
}

/** Compares versions such as 1.10.0 and 1.9; anything that isn't a plain version never counts as newer. */
fun isNewer(candidate: String, current: String): Boolean {
    val new = parts(candidate) ?: return false
    val old = parts(current) ?: return false
    for (i in 0 until maxOf(new.size, old.size)) {
        val difference = new.getOrElse(i) { 0 } - old.getOrElse(i) { 0 }
        if (difference != 0) return difference > 0
    }
    return false
}

private fun parts(version: String): List<Int>? =
    version.split('.').map { it.toIntOrNull() ?: return null }
