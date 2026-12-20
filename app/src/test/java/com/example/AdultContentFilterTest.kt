package com.example

import com.example.blocker.AdultContentFilter
import com.example.blocker.WebBlockReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AdultContentFilterTest {

    @Test
    fun blocksAdultDomainsAndSubdomainsWhenEnabled() {
        val match1 = AdultContentFilter.evaluateBrowserText(
            rawText = "https://www.pornhub.com/view_video.php?viewkey=123",
            adultFilterEnabled = true,
            customBlockedSites = emptySet(),
            customBlockedKeywords = emptySet()
        )
        assertNotNull(match1)
        assertEquals(WebBlockReason.ADULT_CONTENT, match1!!.reason)

        val match2 = AdultContentFilter.evaluateBrowserText(
            rawText = "m.example.xxx/gallery",
            adultFilterEnabled = true,
            customBlockedSites = emptySet(),
            customBlockedKeywords = emptySet()
        )
        assertNotNull(match2)
        assertEquals(WebBlockReason.ADULT_CONTENT, match2!!.reason)
    }

    @Test
    fun enforcesKeywordChecksInsideCompoundAndEncodedUrls() {
        val blockedUrls = listOf(
            "https://www.bestporn.com/watch",
            "https://example.com/free_pornvideo/123",
            "https://site.org/nsfw_pics",
            "https://google.com/search?q=hentai%2Bvideos",
            "https://example.net/xxx-movies/watch",
            "https://site.com/nude_gallery"
        )
        blockedUrls.forEach { url ->
            val match = AdultContentFilter.evaluateBrowserText(
                rawText = url,
                adultFilterEnabled = true,
                customBlockedSites = emptySet(),
                customBlockedKeywords = emptySet()
            )
            assertNotNull("Expected URL to be blocked by keyword check: $url", match)
            assertEquals(WebBlockReason.ADULT_CONTENT, match!!.reason)
        }
    }

    @Test
    fun blocksExplicitKeywordsWithoutFalsePositivesOnStudyWords() {
        val blocked = AdultContentFilter.evaluateBrowserText(
            rawText = "https://google.com/search?q=free+porn+videos",
            adultFilterEnabled = true,
            customBlockedSites = emptySet(),
            customBlockedKeywords = emptySet()
        )
        assertNotNull(blocked)
        assertEquals(WebBlockReason.ADULT_CONTENT, blocked!!.reason)

        // Benign academic terms MUST NOT trigger false positives!
        val safeQueries = listOf(
            "https://en.wikipedia.org/wiki/Assessment",
            "https://khanacademy.org/science/physics",
            "https://example.edu/class/data-analysis",
            "https://docs.android.com/essex-guide",
            "https://en.wikipedia.org/wiki/Cockpit",
            "https://youtube.com/results?search_query=organic+chemistry"
        )
        safeQueries.forEach { url ->
            assertNull(
                "Expected safe URL to pass: $url",
                AdultContentFilter.evaluateBrowserText(url, true, emptySet(), emptySet())
            )
        }
    }

    @Test
    fun blocksCustomAddedSitesAndSubstringKeywordsInsideUrls() {
        val siteMatch = AdultContentFilter.evaluateBrowserText(
            rawText = "https://old.reddit.com/r/memes",
            adultFilterEnabled = true,
            customBlockedSites = setOf("reddit.com"),
            customBlockedKeywords = emptySet()
        )
        assertNotNull(siteMatch)
        assertEquals(WebBlockReason.CUSTOM_SITE, siteMatch!!.reason)

        val embeddedKwMatch = AdultContentFilter.evaluateBrowserText(
            rawText = "https://www.instagram.com/reels/CxYz123/",
            adultFilterEnabled = true,
            customBlockedSites = emptySet(),
            customBlockedKeywords = setOf("reel")
        )
        assertNotNull(embeddedKwMatch)
        assertEquals(WebBlockReason.CUSTOM_KEYWORD, embeddedKwMatch!!.reason)

        val pathKwMatch = AdultContentFilter.evaluateBrowserText(
            rawText = "https://youtube.com/shorts/abc123",
            adultFilterEnabled = true,
            customBlockedSites = emptySet(),
            customBlockedKeywords = setOf("shorts")
        )
        assertNotNull(pathKwMatch)
        assertEquals(WebBlockReason.CUSTOM_KEYWORD, pathKwMatch!!.reason)
    }

    @Test
    fun parsesMultipleCommaSeparatedSitesAndKeywords() {
        assertEquals(
            listOf("reddit.com", "twitch.tv", "example.com"),
            AdultContentFilter.parseSitesList("reddit.com, https://www.Twitch.tv/live, invalid item, example.com, reddit.com")
        )
        assertEquals(
            listOf("shorts", "memes", "gaming"),
            AdultContentFilter.parseKeywordsList("shorts,  Memes , , gaming, shorts")
        )
    }

    @Test
    fun normalizesSiteInputCleanly() {
        assertEquals("reddit.com", AdultContentFilter.normalizeSiteInput("https://www.Reddit.com/r/all/"))
        assertEquals("twitch.tv", AdultContentFilter.normalizeSiteInput("m.twitch.tv"))
        assertEquals("", AdultContentFilter.normalizeSiteInput("not a domain"))
    }
}
