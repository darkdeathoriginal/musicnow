package app.musicnow

import app.musicnow.update.isNewer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VersionTest {
    @Test
    fun `newer versions are offered`() {
        assertTrue(isNewer("1.1.0", "1.0.0"))
        assertTrue(isNewer("1.10.0", "1.9.9"))
        assertTrue(isNewer("2", "1.9.9"))
    }

    @Test
    fun `the same, older and unreadable versions are not`() {
        assertFalse(isNewer("1.1", "1.1.0"))
        assertFalse(isNewer("1.0.9", "1.1.0"))
        assertFalse(isNewer("nightly", "1.1.0"))
        assertFalse(isNewer("2.0.0-beta", "1.1.0"))
    }
}
