package com.example.blocker

import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/**
 * Pure, deterministic, 100% on-device kid-safe web filter engine.
 * Enforces adult domain, URL keyword, search query, and custom blocked site/keyword checks
 * across full decoded URLs (host, path, query string) and browser address bars.
 */
object AdultContentFilter {

    const val PRIVATE_DNS_HOSTNAME = "family.adguard-dns.com"

    private val ADULT_TLDS = setOf(
        "xxx", "porn", "adult", "sex", "sexy", "cam", "cams", "tube", "xnxx"
    )

    // Curated kid-safe adult domain suffixes (matched strictly as exact domain or subdomain).
    private val BUILT_IN_ADULT_DOMAINS = setOf(
        "pornhub.com", "xvideos.com", "xnxx.com", "xhamster.com", "redtube.com",
        "youporn.com", "tube8.com", "spankbang.com", "beeg.com", "brazzers.com",
        "bangbros.com", "realitykings.com", "naughtyamerica.com", "mofos.com",
        "chaturbate.com", "stripchat.com", "bongacams.com", "cam4.com", "myfreecams.com",
        "livejasmin.com", "onlyfans.com", "fansly.com", "manyvids.com", "clips4sale.com",
        "rule34.xxx", "nhentai.net", "hanime.tv", "hentaihaven.xxx", "e-hentai.org",
        "exhentai.org", "gelbooru.com", "danbooru.donmai.us", "sankakucomplex.com",
        "eporner.com", "txxx.com", "hclips.com", "vporn.com", "porntrex.com",
        "motherless.com", "heavy-r.com", "efukt.com", "hqporner.com", "daftsex.com",
        "fapello.com", "coomer.su", "kemono.su", "thothub.to", "leakedmodels.com",
        "erome.com", "literotica.com", "sex.com", "porn.com", "adultfriendfinder.com",
        "fling.com", "ashleymadison.com", "camsoda.com", "flirt4free.com", "jerkmate.com",
        "imlive.com", "streamate.com", "jasmin.com", "porndude.com", "theporndude.com",
        "mrskin.com", "playboy.com", "penthouse.com", "hustler.com", "brazzersnetwork.com",
        "wicked.com", "vivid.com", "digitalplayground.com", "blacked.com", "vixen.com",
        "tushy.com", "deeper.com", "slayed.com", "teamskeet.com", "nubiles.net",
        "twistys.com", "babes.com", "fakehub.com", "spizoo.com", "julesjordan.com",
        "evilangel.com", "kink.com", "burningangel.com", "girlsway.com", "metart.com",
        "hegre.com", "joymii.com", "femjoy.com", "xart.com", "watchmygf.me",
        "tnaflix.com", "drtuber.com", "sunporno.com", "empflix.com", "alotporn.com",
        "fuq.com", "gotporn.com", "porn300.com", "pornone.com", "upornia.com",
        "javhd.com", "javbus.com", "missav.com", "jable.tv", "supjav.com",
        "r18.com", "dmm.co.jp", "pornhd.com", "4tube.com", "fapvid.com",
        "porngo.com", "pornhat.com", "pornpics.com", "imagefap.com", "xbooru.com",
        "f95zone.to", "nutaku.net", "luscious.net", "multporn.net", "8muses.com",
        "tsumino.com", "hitomi.la", "asmhentai.com", "pururin.to", "nudevista.com",
        "tubegalore.com", "tblop.com", "ixxx.com", "pornmd.com", "findtubes.com"
    )

    // Unambiguous explicit tokens that are safe for direct substring matching anywhere inside
    // URLs (hosts, paths, query strings, and compound words like "bestporn", "free_pornvideo", "nsfw_pics").
    private val UNCONDITIONAL_URL_KEYWORDS = listOf(
        "porn", "pornhub", "xvideos", "xnxx", "xhamster", "redtube", "youporn",
        "spankbang", "brazzers", "chaturbate", "stripchat", "bongacams", "onlyfans",
        "fansly", "hentai", "nsfw", "blowjob", "handjob", "footjob", "creampie",
        "bukkake", "gangbang", "threesome", "orgasm", "masturbat", "erotica",
        "stripclub", "camgirl", "camboy", "sextape", "sexting", "bdsm", "dildo",
        "vibrator", "bestiality", "rule34", "doujinshi", "ahegao", "eporner",
        "porntrex", "hqporner", "daftsex", "fapello", "pornpics", "imagefap",
        "missav", "javhd", "javbus", "f95zone", "nutaku", "nhentai", "hanime",
        "playboy", "penthouse", "deepfake porn", "webcam sex", "escort service"
    )

    // Shorter or ambiguous explicit keywords matched strictly on word/URL-segment boundaries
    // so benign study words ("assessment", "analysis", "class", "essex", "cockpit", "cocktail") never trigger.
    private val BOUNDARY_ADULT_KEYWORDS = listOf(
        "sex", "xxx", "nude", "nudes", "nudity", "naked", "boobs", "tits", "pussy",
        "cock", "dick", "fap", "fapping", "erotic", "stripper", "sex tape", "sex video",
        "sex chat", "sext", "milf", "fetish", "incest", "ecchi", "jav", "hot girls naked",
        "adult video", "adult site", "adult videos", "adult sites"
    )

    private val BOUNDARY_KEYWORD_REGEXES: List<Regex> = BOUNDARY_ADULT_KEYWORDS.map { kw ->
        Regex("\\b${Regex.escape(kw)}\\b", RegexOption.IGNORE_CASE)
    }

    /**
     * Normalizes a single user input or browser bar text into a clean lowercase host string.
     */
    fun normalizeSiteInput(raw: String): String {
        val trimmed = raw.trim().lowercase(Locale.ROOT)
        if (trimmed.isEmpty()) return ""
        val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val parsedHost = runCatching { URI(withScheme).host }.getOrNull()
        val rawHost = (parsedHost ?: trimmed.substringBefore('/').substringBefore('?').substringBefore('#'))
            .trim()
            .trimEnd('.')
            .removePrefix("www.")
            .removePrefix("m.")
        return rawHost.takeIf { it.contains('.') && !it.contains(' ') } ?: ""
    }

    fun normalizeKeywordInput(raw: String): String {
        return raw.trim()
            .lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
    }

    /**
     * Splits comma-separated (also semicolon/newline-separated) site inputs into unique valid domains.
     */
    fun parseSitesList(rawInput: String): List<String> {
        return rawInput
            .split(',', ';', '\n')
            .map { normalizeSiteInput(it) }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    /**
     * Splits comma-separated (also semicolon/newline-separated) keyword inputs into unique normalized entries.
     */
    fun parseKeywordsList(rawInput: String): List<String> {
        return rawInput
            .split(',', ';', '\n')
            .map { normalizeKeywordInput(it) }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    /**
     * Decodes percent-encoded URL characters safely without throwing on stray '%' symbols.
     */
    private fun decodeUrlText(raw: String): String {
        val lower = raw.lowercase(Locale.ROOT)
        return runCatching {
            URLDecoder.decode(lower.replace("+", "%2B"), Charsets.UTF_8.name())
        }.getOrElse {
            lower
                .replace("%20", " ")
                .replace("%2b", "+")
                .replace("%2d", "-")
                .replace("%5f", "_")
                .replace("%2f", "/")
                .replace("%3f", "?")
                .replace("%26", "&")
                .replace("%3d", "=")
        }
    }

    /**
     * Evaluates text captured from a browser address bar, URL, page title, or search input.
     * Returns a safe WebBlockMatch (never leaking explicit words) or null if allowed.
     */
    fun evaluateBrowserText(
        rawText: String,
        adultFilterEnabled: Boolean,
        customBlockedSites: Set<String>,
        customBlockedKeywords: Set<String>
    ): WebBlockMatch? {
        val text = rawText.trim()
        if (text.isEmpty()) return null

        val lower = text.lowercase(Locale.ROOT)
        val decoded = decodeUrlText(text)

        // 1. Check host/domain against custom blocked sites and built-in adult domains/TLDs.
        val candidateHost = extractCandidateHost(lower) ?: extractCandidateHost(decoded)
        if (candidateHost != null) {
            if (customBlockedSites.any { site -> matchesDomain(candidateHost, site) }) {
                return WebBlockMatch(reason = WebBlockReason.CUSTOM_SITE, safeLabel = candidateHost)
            }
            if (adultFilterEnabled) {
                val tld = candidateHost.substringAfterLast('.', "")
                if (tld in ADULT_TLDS) {
                    return WebBlockMatch(reason = WebBlockReason.ADULT_CONTENT, safeLabel = "Restricted adult website")
                }
                if (BUILT_IN_ADULT_DOMAINS.any { domain -> matchesDomain(candidateHost, domain) }) {
                    return WebBlockMatch(reason = WebBlockReason.ADULT_CONTENT, safeLabel = "Restricted adult website")
                }
            }
        }

        // Also check full decoded text when a custom blocked domain appears embedded inside a URL/search query.
        if (customBlockedSites.isNotEmpty()) {
            for (rawSite in customBlockedSites) {
                val site = normalizeSiteInput(rawSite)
                if (site.isEmpty()) continue
                if (matchesUrlDomainToken(decoded, site)) {
                    return WebBlockMatch(reason = WebBlockReason.CUSTOM_SITE, safeLabel = site)
                }
            }
        }

        // 2. Build tokenized view splitting URL delimiters for clean boundary matching.
        val searchable = decoded
            .replace('+', ' ')
            .replace('_', ' ')
            .replace('-', ' ')
            .replace('/', ' ')
            .replace('?', ' ')
            .replace('&', ' ')
            .replace('=', ' ')
            .replace('.', ' ')
            .replace(':', ' ')
            .replace('#', ' ')
            .replace('%', ' ')

        // 3. Enforce custom blocked keywords directly inside full URLs, hosts, paths, queries, and text.
        //    Case-insensitive substring matching guarantees "shorts" blocks "youtube.com/shorts/abc",
        //    "reel" blocks "instagram.com/reels", and "example" blocks "myexample123.com".
        for (rawKw in customBlockedKeywords) {
            val kw = normalizeKeywordInput(rawKw)
            if (kw.isEmpty()) continue
            if (decoded.contains(kw) || searchable.contains(kw)) {
                return WebBlockMatch(reason = WebBlockReason.CUSTOM_KEYWORD, safeLabel = kw)
            }
        }

        // 4. Enforce built-in kid-safe adult keywords inside URLs and browser text.
        if (adultFilterEnabled) {
            if (UNCONDITIONAL_URL_KEYWORDS.any { kw -> decoded.contains(kw) || searchable.contains(kw) }) {
                return WebBlockMatch(reason = WebBlockReason.ADULT_CONTENT, safeLabel = "Restricted adult content")
            }
            if (BOUNDARY_KEYWORD_REGEXES.any { it.containsMatchIn(searchable) }) {
                return WebBlockMatch(reason = WebBlockReason.ADULT_CONTENT, safeLabel = "Restricted adult content")
            }
        }

        return null
    }

    private fun matchesUrlDomainToken(decodedUrl: String, blockedDomain: String): Boolean {
        val escaped = Regex.escape(blockedDomain)
        return Regex("(^|[\\s/\\.@:\\?&=])$escaped($|[\\s/\\?&#:])", RegexOption.IGNORE_CASE)
            .containsMatchIn(decodedUrl)
    }

    private fun extractCandidateHost(lowerText: String): String? {
        val candidate = lowerText.trim()
        if (candidate.isEmpty()) return null
        val withScheme = if (candidate.contains("://")) candidate else "https://$candidate"
        val host = runCatching { URI(withScheme).host }.getOrNull()
        val cleaned = (host ?: candidate.substringBefore('/').substringBefore('?').substringBefore(' '))
            .trim()
            .trimEnd('.')
            .removePrefix("www.")
        return cleaned.takeIf {
            it.contains('.') && !it.contains(' ') && it.length >= 4 && !it.startsWith('.')
        }
    }

    private fun matchesDomain(host: String, blockedDomain: String): Boolean {
        val cleanBlocked = blockedDomain.trim().lowercase(Locale.ROOT).removePrefix("www.").trimEnd('.')
        if (cleanBlocked.isEmpty()) return false
        return host == cleanBlocked || host.endsWith(".$cleanBlocked")
    }
}

enum class WebBlockReason {
    ADULT_CONTENT,
    CUSTOM_SITE,
    CUSTOM_KEYWORD
}

data class WebBlockMatch(
    val reason: WebBlockReason,
    val safeLabel: String
)
