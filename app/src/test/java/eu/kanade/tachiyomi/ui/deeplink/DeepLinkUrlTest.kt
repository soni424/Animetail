package eu.kanade.tachiyomi.ui.deeplink

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DeepLinkUrlTest {
    @Test
    fun parsesFirstLinkInShareText() {
        assertEquals(
            "example.com" to "/manga/naruto/?ref=1",
            parseLink("Naruto - read it at https://www.Example.com/manga/naruto/?ref=1 now"),
        )
        assertNull(parseLink("naruto"))
        assertNull(parseLink("https://example.com/"))
    }

    @Test
    fun matchesSourceSiteIgnoringWww() {
        assertTrue(isSameSite("https://www.example.com", "example.com"))
        assertTrue(isSameSite("https://example.org", "example.com"))
        assertFalse(isSameSite("https://other.com", "example.com"))
        assertFalse(isSameSite("not a url", "example.com"))
    }
}
