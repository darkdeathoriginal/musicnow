package app.musicnow

import app.musicnow.engine.YoutubeLink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class YoutubeLinkTest {
    private val id = "dQw4w9WgXcQ"

    @Test
    fun `finds the id in every kind of link`() {
        for (link in listOf(
            "https://www.youtube.com/watch?v=$id",
            "https://m.youtube.com/watch?app=desktop&v=$id&t=10s",
            "https://music.youtube.com/watch?v=$id&list=RD",
            "https://youtu.be/$id?si=abc",
            "https://youtube.com/shorts/$id",
            "https://www.youtube.com/live/$id?feature=share",
            "youtu.be/$id",
            "Listen to this: https://youtu.be/$id.",
        )) assertEquals(link, id, YoutubeLink.videoId(link))
    }

    @Test
    fun `everything else is a search`() {
        for (text in listOf(
            "faded alan walker",
            id,
            "https://example.com/watch?v=$id",
            "https://youtube.com.example.com/watch?v=$id",
            "https://www.youtube.com/@channel",
            "https://youtu.be/short",
        )) assertNull(text, YoutubeLink.videoId(text))
    }
}
